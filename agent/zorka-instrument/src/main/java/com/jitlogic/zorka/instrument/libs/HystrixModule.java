/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * Netflix Hystrix commands (Module {@code libs/hystrix}, Probe Group {@code resilience}): {@code HYSTRIX_COMMAND_OUT},
 * a command as its caller sees it, with its outcome and {@code breaker.calls}, and {@code HYSTRIX_COMMAND_IN}, its
 * work on the thread of the command.
 */
public class HystrixModule extends AgentModule {

    private static final String THIS = "THIS";

    private final Dyn dyn;
    private final CounterMetric calls;

    public HystrixModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        boolean trace = tm.traceEnabled();
        boolean dtrace = tm.dtraceEnabled();
        int dtraceFlags = tm.dtraceInputFlags();
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        ProbeGroup group = ctx.group(BreakerMetrics.GROUP);
        this.dyn = ctx.dyn();
        this.calls = BreakerMetrics.calls(group);

        group.add(spy.instrument("HYSTRIX_COMMAND_OUT")
            .onEnter(
                spy.fetchArg(THIS, 0),
                trace ? tracer.begin(TraceTypes.BREAKER) : null,
                trace ? state() : null,
                dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                dtrace ? spy.shelve("HYSTRIX", 120000, true, THIS, "DTRACE") : null)
            .onError(tracer.markError())
            .onSubmit(
                outcome(),
                trace ? tracer.formatAttrs(ctx.agentAttrs(), BreakerMetrics.SYSTEM, BreakerMetrics.HYSTRIX,
                    "breaker.group", "${THIS.commandGroup}", BreakerMetrics.NAME, "${THIS.commandKey}") : null,
                trace ? tracer.attr(BreakerMetrics.STATE, BreakerMetrics.STATE) : null,
                trace ? tracer.attr(BreakerMetrics.OUTCOME, BreakerMetrics.OUTCOME) : null)
            .include(spy.byMethod("com.netflix.hystrix.HystrixCommand", "execute")));

        group.add(spy.instrument("HYSTRIX_COMMAND_IN")
            .onEnter(
                spy.fetchArg(THIS, 0),
                trace ? tracer.begin(TraceTypes.BREAKER) : null,
                dtrace ? spy.unshelve("HYSTRIX", true, THIS, "DTRACE") : null,
                dtrace ? tracer.dtraceInput(dtraceFlags, Tracer.DFK_SERVER) : null)
            .onError(tracer.markError())
            .onSubmit(
                trace ? tracer.formatAttrs(ctx.agentAttrs(), BreakerMetrics.SYSTEM, BreakerMetrics.HYSTRIX,
                    "breaker.group", "${THIS.commandGroup}", BreakerMetrics.NAME, "${THIS.commandKey}") : null)
            .include(
                spy.byMethod(0, ctx.config().string("hystrix.command.class",
                    "com.netflix.hystrix.contrib.javanica.command.GenericCommand"), "run", null),
                spy.byMethod(0, "org.springframework.cloud.openfeign.support.FallbackCommand", "run", null),
                spy.byMethod(0, "com.netflix.hystrix.contrib.javanica.command.BatchHystrixCommand", "run", null)));
    }

    /** The state of the command's breaker before the call. */
    private SpyProcessor state() {
        return rec -> {
            Object command = rec.get(THIS);
            if (command != null) {
                rec.put(BreakerMetrics.STATE, is(command, "circuitBreakerOpen") ? "open" : "closed");
            }
            return rec;
        };
    }

    /** What became of the command, a fallback notwithstanding; also counts it. */
    private SpyProcessor outcome() {
        return rec -> {
            Object command = rec.get(THIS);
            if (command != null) {
                String outcome = is(command, "responseShortCircuited") || is(command, "responseRejected")
                    ? BreakerMetrics.REJECTED
                    : is(command, "successfulExecution") ? BreakerMetrics.SUCCESS : BreakerMetrics.ERROR;
                rec.put(BreakerMetrics.OUTCOME, outcome);
                Object name = dyn.get(command, "commandKey", "name");
                if (name instanceof String) {
                    calls.add(1, BreakerMetrics.HYSTRIX, (String) name, outcome);
                }
            }
            return rec;
        };
    }

    private boolean is(Object command, String property) {
        return Boolean.TRUE.equals(dyn.get(command, property));
    }
}
