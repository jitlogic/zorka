/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.libs.BreakerMetrics;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * The Probes of Resilience4j's CircuitBreaker. Its decorators are lambdas and interface methods, which cannot be
 * hooked; every synchronous one asks {@code CircuitBreakerStateMachine} for permission and tells it the outcome on
 * the caller's thread, so a protected call is an Async Span between the two. The two meet in {@link BreakerCalls}.
 *
 * <p>An outcome is matched by thread and breaker only. The coroutine functions of {@code resilience4j-kotlin} ask for
 * permission in the same way but may suspend before the outcome, so their calls get no Span, except the
 * {@code rejected} one of a refused call: each time their code runs, in the first run and in every resumption, a
 * frame of {@link BreakerCalls} keeps their permission and outcome apart from the other calls of the thread. Two
 * cases are left. A synchronous call of the same breaker inside the block of {@code executeSuspendFunction} that
 * throws an {@code Error} stays open above the frame, and the coroutine's outcome ends its Span. And the frame takes
 * the first permission that returns: a synchronous call in an event consumer that runs before the coroutine has its
 * own (of a state transition) loses its Span, and the coroutine call begins one. That Span ends with the call's own
 * outcome or with that of an asynchronous call of the same breaker that completes inside the block, or is dropped.
 * The metrics do not depend on the match; a call that only releases its permission has no outcome and is not
 * counted.</p>
 *
 * <p>The first processor of each stage does all the work that has a state. It leaves the key of the call's Span in
 * {@code KEY}, or none, and the Span processors after it do nothing without one. Outcomes are taken at entry, before
 * the breaker's own bookkeeping and the application's event consumers and predicates.</p>
 */
final class CircuitBreakerProbes {

    private static final String BREAKER =
        "io.github.resilience4j.circuitbreaker.internal.CircuitBreakerStateMachine";

    private static final String TIME_UNIT = "java.util.concurrent.TimeUnit";

    private static final String INTERFACE = "io.github.resilience4j.circuitbreaker.CircuitBreaker";
    /** The class {@code CircuitBreaker.kt} of resilience4j-kotlin is compiled to. */
    private static final String SUSPEND = "io.github.resilience4j.kotlin.circuitbreaker.CircuitBreakerKt";
    /** The block of the flow that {@code Flow<T>.circuitBreaker(…)} returns, as compiled. */
    private static final String FLOW =
        "io.github.resilience4j.kotlin.circuitbreaker.FlowCircuitBreakerKt$circuitBreaker$1";
    /** Its {@code onCompletion} block, which tells the breaker the outcome. */
    private static final String FLOW_END = FLOW + "$source$1";

    private static final String THIS = "THIS";
    private static final String KEY = "KEY";
    private static final String ERR = "ERR";
    private static final String PERMITTED = "PERMITTED";
    private static final String PREVIOUS = "PREVIOUS";
    private static final String FRAME = "FRAME";
    private static final String ERROR_TYPE = "error.type";

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final BreakerCalls open;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final boolean trace;
    private final CounterMetric calls;
    private final CounterMetric transitions;
    private final GaugeSet states;

    CircuitBreakerProbes(ModuleContext ctx, ProbeGroup group, BreakerCalls open) {
        this.ctx = ctx;
        this.group = group;
        this.open = open;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.trace = ctx.require(TracerModule.class).traceEnabled();
        this.calls = BreakerMetrics.calls(group);
        this.transitions = BreakerMetrics.transitions(group);
        this.states = BreakerMetrics.states(group);
    }

    void register() {
        group.add(
            // the constructors chain: tracking the same object again does nothing
            spy.instrument("R4J_CB_INIT")
                .onReturn(spy.fetchArg(THIS, 0), LimiterSupport.named(dyn, BreakerMetrics.NAME),
                    spy.trackState(states, LimiterSupport.NAMED, BreakerMetrics.NAME))
                .include(spy.byMethod(0, BREAKER, "<init>", null)),

            spy.instrument("R4J_CB_ACQUIRE")
                .onEnter(spy.fetchArg(THIS, 0), state())
                .onReturn(begin(permitted()))
                .onError(end(begin(spy.fetchError(ERR), refused())))
                .include(spy.byMethod(Spy.AC_PUBLIC, BREAKER, "acquirePermission", "void", Spy.SM_NOARGS)),

            spy.instrument("R4J_CB_TRY_ACQUIRE")
                .onReturn(spy.fetchArg(THIS, 0), spy.fetchRetVal(PERMITTED), tried())
                .include(spy.byMethod(Spy.AC_PUBLIC, BREAKER, "tryAcquirePermission", "boolean", Spy.SM_NOARGS)),

            spy.instrument("R4J_CB_SUCCESS")
                .onEnter(end(spy.fetchArg(THIS, 0), succeeded()))
                .include(spy.byMethod(Spy.AC_PUBLIC, BREAKER, "onSuccess", "void", "long", TIME_UNIT)),

            spy.instrument("R4J_CB_ERROR")
                .onEnter(end(spy.fetchArg(THIS, 0), spy.fetchArg(ERR, 3), failed()))
                .include(spy.byMethod(Spy.AC_PUBLIC, BREAKER, "onError", "void", "long", TIME_UNIT,
                    "java.lang.Throwable")),

            // a result recorded as failure goes to the state object, any other one to the public onSuccess
            spy.instrument("R4J_CB_RESULT")
                .onEnter(spy.fetchArg(THIS, 0), beginResult())
                .onReturn(end(endResult()))
                .onError(dropResult())
                .include(spy.byMethod(Spy.AC_PUBLIC, BREAKER, "onResult", "void", "long", TIME_UNIT,
                    "java.lang.Object")),

            // also the breaker's own transitions, which call the same methods; no guard: no transition calls another,
            // but an event consumer of the application may change a second breaker inside the first one's transition
            spy.instrument("R4J_CB_TRANSITION")
                .onEnter(spy.fetchArg(THIS, 0), state())
                .onReturn(changed())
                .include(spy.byMethod(Spy.AC_PUBLIC, BREAKER, "~transitionTo.*", "void"),
                    spy.byMethod(Spy.AC_PUBLIC, BREAKER, "reset", "void", Spy.SM_NOARGS)));
        // without Spans no call is recorded, so there is nothing to keep apart
        if (trace) {
            registerCoroutines();
        }
    }

    /**
     * The methods in which the code of a coroutine call runs and reaches the breaker: a frame of {@link BreakerCalls}
     * from the entry of each to its exit.
     */
    private void registerCoroutines() {
        group.add(
            // static, so argument 0 is the breaker; a resumption calls it again, with null
            spy.instrument("R4J_CB_SUSPEND")
                .onEnter(spy.fetchArg(THIS, 0), enterSuspend())
                .onReturn(leave())
                .onError(leave())
                .include(spy.byMethod(Spy.AC_PUBLIC, SUSPEND, "executeSuspendFunction", "java.lang.Object",
                    INTERFACE, "kotlin.jvm.functions.Function2", "kotlin.jvm.functions.Function1",
                    "kotlin.coroutines.Continuation")),

            spy.instrument("R4J_CB_FLOW")
                .onEnter(enterFrame(true))
                .onReturn(leave())
                .onError(leave())
                .include(spy.byMethod(Spy.AC_PUBLIC, FLOW, "invokeSuspend", "java.lang.Object", "java.lang.Object")),

            spy.instrument("R4J_CB_FLOW_END")
                .onEnter(enterFrame(false))
                .onReturn(leave())
                .onError(leave())
                .include(spy.byMethod(Spy.AC_PUBLIC, FLOW_END, "invokeSuspend", "java.lang.Object",
                    "java.lang.Object")));
    }

    /** @param asks true when the code is going to ask for a permission of its own */
    private SpyProcessor enterFrame(boolean asks) {
        return rec -> {
            rec.put(FRAME, open.enter(asks));
            return rec;
        };
    }

    private SpyProcessor enterSuspend() {
        return rec -> {
            rec.put(FRAME, open.enter(rec.get(THIS) != null));
            return rec;
        };
    }

    private SpyProcessor leave() {
        return rec -> {
            open.leave(rec.get(FRAME));
            return rec;
        };
    }

    private SpyProcessor state() {
        return rec -> {
            rec.put(BreakerMetrics.STATE, stateOf(rec.get(THIS)));
            return rec;
        };
    }

    private SpyProcessor changed() {
        return rec -> {
            Object breaker = rec.get(THIS);
            Object before = rec.get(BreakerMetrics.STATE);
            String after = stateOf(breaker);
            String name = before != null && after != null && !before.equals(after) ? nameOf(breaker) : null;
            if (name != null) {
                transitions.add(1, BreakerMetrics.RESILIENCE4J, name, after);
            }
            return rec;
        };
    }

    private SpyProcessor permitted() {
        return rec -> {
            Object breaker = rec.get(THIS);
            String name = nameOf(breaker);
            if (trace && name != null) {
                describe(rec, name);
                rec.put(KEY, open.push(breaker));
            }
            return rec;
        };
    }

    /** The Span of a refused call begins and ends here, so it is not among the open ones. */
    private SpyProcessor refused() {
        return rec -> {
            String name = nameOf(rec.get(THIS));
            if (name != null) {
                count(name, BreakerMetrics.REJECTED);
                describe(rec, name);
                outcome(rec, BreakerMetrics.REJECTED, new Object());
                rec.put(ERROR_TYPE, errorType(rec.get(ERR)));
            }
            return rec;
        };
    }

    private SpyProcessor tried() {
        return rec -> {
            String name = Boolean.FALSE.equals(rec.get(PERMITTED)) ? nameOf(rec.get(THIS)) : null;
            if (name != null) {
                count(name, BreakerMetrics.REJECTED);
            }
            return rec;
        };
    }

    private SpyProcessor succeeded() {
        return rec -> {
            Object breaker = rec.get(THIS);
            if (breaker != null) {
                open.reported(breaker);
                close(rec, breaker, BreakerMetrics.SUCCESS);
            }
            return rec;
        };
    }

    private SpyProcessor failed() {
        return rec -> {
            Object breaker = rec.get(THIS);
            if (breaker != null) {
                fail(rec, breaker, rec.get(ERR));
            }
            return rec;
        };
    }

    private SpyProcessor beginResult() {
        return rec -> {
            Object breaker = rec.get(THIS);
            if (breaker != null) {
                rec.put(PREVIOUS, open.beginResult(breaker));
            }
            return rec;
        };
    }

    private SpyProcessor endResult() {
        return rec -> {
            Object breaker = rec.get(THIS);
            if (breaker != null && open.endResult(breaker, rec.get(PREVIOUS))) {
                fail(rec, breaker, null);
            }
            return rec;
        };
    }

    /** The application's predicate threw: the decorator tells the breaker an error next. */
    private SpyProcessor dropResult() {
        return rec -> {
            Object breaker = rec.get(THIS);
            if (breaker != null) {
                open.endResult(breaker, rec.get(PREVIOUS));
            }
            return rec;
        };
    }

    /** @param error the exception; anything else, null too, when there is none to show */
    private void fail(Map<String, Object> rec, Object breaker, Object error) {
        close(rec, breaker, BreakerMetrics.ERROR);
        rec.put(ERR, error != null ? error : Boolean.TRUE);
        rec.put(ERROR_TYPE, errorType(error));
    }

    private void close(Map<String, Object> rec, Object breaker, String outcome) {
        Object key = trace ? open.pop(breaker) : null;
        String name = nameOf(breaker);
        if (name != null) {
            count(name, outcome);
        }
        outcome(rec, outcome, key);
    }

    private void count(String name, String outcome) {
        calls.add(1, BreakerMetrics.RESILIENCE4J, name, outcome);
    }

    private static void describe(Map<String, Object> rec, String name) {
        rec.put(BreakerMetrics.SYSTEM, BreakerMetrics.RESILIENCE4J);
        rec.put(BreakerMetrics.NAME, name);
    }

    private static void outcome(Map<String, Object> rec, String outcome, Object key) {
        rec.put(BreakerMetrics.OUTCOME, outcome);
        rec.put(KEY, key);
    }

    private static String errorType(Object error) {
        return error instanceof Throwable ? error.getClass().getName() : "_OTHER";
    }

    /** The stage, then the begin of the Span of {@code KEY}. */
    private SpyDefArg[] begin(SpyDefArg... stage) {
        return !trace ? stage : append(stage,
            tracer.asyncBegin(TraceTypes.BREAKER, KEY),
            new AgentAttrs(spy, tracer, KEY, ctx.agentAttrs()),
            asyncAttr(BreakerMetrics.SYSTEM), asyncAttr(BreakerMetrics.NAME), asyncAttr(BreakerMetrics.STATE));
    }

    /** The stage, then the end of the Span of {@code KEY}, with the error in {@code ERR}. */
    private SpyDefArg[] end(SpyDefArg... stage) {
        return !trace ? stage : append(stage,
            asyncAttr(BreakerMetrics.OUTCOME), asyncAttr(ERROR_TYPE), tracer.asyncEnd(KEY, ERR));
    }

    private static SpyDefArg[] append(SpyDefArg[] stage, SpyDefArg... more) {
        SpyDefArg[] all = Arrays.copyOf(stage, stage.length + more.length, SpyDefArg[].class);
        System.arraycopy(more, 0, all, stage.length, more.length);
        return all;
    }

    /** Copies the record field named as an attribute onto the Span of {@code KEY}. */
    private SpyProcessor asyncAttr(String name) {
        return tracer.asyncAttr(KEY, name, name);
    }

    /** @return the breaker's name; null when it has none, and nothing is recorded of it */
    private String nameOf(Object breaker) {
        return LimiterSupport.nameOf(dyn, breaker);
    }

    private String stateOf(Object breaker) {
        Object state = breaker != null ? dyn.get(breaker, "state") : null;
        return state instanceof Enum ? ((Enum<?>) state).name().toLowerCase(Locale.ROOT) : null;
    }
}
