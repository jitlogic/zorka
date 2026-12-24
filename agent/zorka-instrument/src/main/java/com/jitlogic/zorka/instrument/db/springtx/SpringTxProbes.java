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
package com.jitlogic.zorka.instrument.db.springtx;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Arrays;

/**
 * {@code doCommit} and {@code doRollback} are the methods of a manager that Spring calls only for a physical
 * transaction: participating and savepoint scopes are not seen.
 */
final class SpringTxProbes {

    private static final String SUPPORT = "org.springframework.transaction.support.";
    private static final String MANAGER = SUPPORT + "AbstractPlatformTransactionManager";
    private static final String STATUS = SUPPORT + "DefaultTransactionStatus";

    /** One record per completion, also when a manager's method calls its superclass's. */
    private static final String GUARD = "spring.tx";

    private static final String OUTCOME = "TX_OUTCOME";
    private static final String ERR = "ERR";
    private static final String THROWN = "TX_THROWN";
    private static final String CAUSE = "TX_CAUSE";
    private static final String PREVIOUS = "TX_PREV";

    private static final String ASPECT = "org.springframework.transaction.interceptor.TransactionAspectSupport";
    private static final String THROWABLE = "java.lang.Throwable";

    private final Spy spy;
    private final Tracer tracer;
    private final ProbeGroup group;
    private final CallMetric duration;
    /**
     * Class name of what the current rollback is caused by; a provider puts it and takes it back. Not static, so that
     * a reloaded Module starts clean.
     */
    private final ThreadLocal<String> cause = new ThreadLocal<String>();

    SpringTxProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.group = group;
        this.duration = group.metrics().call("spring.tx.completion.duration", "s", "spring.tx.completion",
            "spring.tx.outcome");
    }

    /** @return the cause slot of this thread */
    String currentCause() {
        return cause.get();
    }

    /**
     * The places that know why they roll back. No guard: they nest ({@code doRollbackOnCommitException} runs inside
     * {@code completeTransactionAfterThrowing}).
     */
    void causes() {
        String info = ASPECT + "$TransactionInfo";
        group.add(
            spy.instrument("SPRING_TX_CAUSE")
                .onEnter(spy.fetchArg(THROWN, 2), provide())
                .onReturn(restore())
                .onError(restore())
                .include(
                    // 6.x
                    provider(ASPECT, "completeTransactionAfterThrowing", info, THROWABLE),
                    provider(SUPPORT + "TransactionTemplate", "rollbackOnException",
                        "org.springframework.transaction.TransactionStatus", THROWABLE),
                    provider(MANAGER, "doRollbackOnCommitException", STATUS, THROWABLE)),
            // 7.x
            spy.instrument("SPRING_TX_CAUSE_ARG3")
                .onEnter(spy.fetchArg(THROWN, 3), provide())
                .onReturn(restore())
                .onError(restore())
                .include(provider(ASPECT, "completeTransactionAfterThrowing", info, ASPECT + "$InvocationCallback",
                    THROWABLE)));
    }

    /** A method of exactly these argument types, of any access. */
    private SpyMatcher provider(String type, String method, String... argTypes) {
        String[] exact = Arrays.copyOf(argTypes, argTypes.length + 1);
        exact[argTypes.length] = Spy.SM_NOARGS;
        return spy.byMethod(0, type, method, null, exact);
    }

    private SpyProcessor provide() {
        return rec -> {
            rec.put(PREVIOUS, cause.get());
            Object thrown = rec.get(THROWN);
            if (thrown instanceof Throwable) {
                cause.set(thrown.getClass().getName());
            } else {
                cause.remove();
            }
            return rec;
        };
    }

    private SpyProcessor restore() {
        return rec -> {
            Object previous = rec.get(PREVIOUS);
            if (previous instanceof String) {
                cause.set((String) previous);
            } else {
                cause.remove();
            }
            return rec;
        };
    }

    void completions() {
        group.add(
            spy.instrument("SPRING_TX_COMMIT")
                .guard(GUARD)
                .onEnter(spy.put(OUTCOME, "commit"))
                .onReturn(outcomeAttr())
                .onError(spy.fetchError(ERR), errorType())
                .onSubmit(spy.callStats(duration, "T", OUTCOME))
                .include(completion("doCommit")),
            spy.instrument("SPRING_TX_ROLLBACK")
                .guard(GUARD)
                .onEnter(spy.put(OUTCOME, "rollback"), rollbackCause())
                .onReturn(outcomeAttr(), causeAttr())
                .onError(spy.fetchError(ERR), errorType(), outcomeAttr(), causeAttr())
                .onSubmit(spy.callStats(duration, "T", OUTCOME))
                .include(completion("doRollback")));
    }

    private SpyMatcher completion(String method) {
        return spy.bySuperclassAndMethod(0, MANAGER, method, null, STATUS, Spy.SM_NOARGS);
    }

    private SpyProcessor rollbackCause() {
        return rec -> {
            rec.put(CAUSE, cause.get());
            return rec;
        };
    }

    /** Sets nothing without a cause. */
    private SpyProcessor causeAttr() {
        return tracer.attr("spring.tx.rollback_cause", CAUSE);
    }

    private SpyProcessor errorType() {
        return spy.format(Spy.ERROR_TYPE, "${ERR.class.name}");
    }

    /** On the nearest enclosing Span, which outlives the completion; nothing without one. */
    private SpyProcessor outcomeAttr() {
        return tracer.attr("spring.tx.outcome", OUTCOME);
    }
}
