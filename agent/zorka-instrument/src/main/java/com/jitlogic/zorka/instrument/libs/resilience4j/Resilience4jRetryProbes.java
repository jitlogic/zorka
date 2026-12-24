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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.spring.resilience.RetryRecorder;

import java.util.Map;

/**
 * The Probes of Resilience4j's Retry. Each synchronous operation has a context of its own, which counts the failed
 * attempts ({@code numOfAttempts}) and is told how each attempt ended. {@code R4J_RETRY_COMPLETE} sees an operation
 * end with a result, {@code R4J_RETRY_ERROR} one that ends with an exception, which is when the context throws.
 */
final class Resilience4jRetryProbes {

    private static final String CONTEXT_CLASS = "io.github.resilience4j.retry.internal.RetryImpl$ContextImpl";

    private static final String CONTEXT = "R4J_CONTEXT";
    private static final String BEFORE = "R4J_BEFORE";

    private Resilience4jRetryProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, RetryRecorder recorder) {
        Spy spy = ctx.spy();
        Dyn dyn = ctx.dyn();
        group.add(
            spy.instrument("R4J_RETRY_COMPLETE")
                .onEnter(spy.fetchArg(CONTEXT, 0))
                .onReturn(completed(dyn), recorder.record())
                .onError(refused(dyn), recorder.record())
                .include(spy.byMethod(Spy.AC_PUBLIC, CONTEXT_CLASS, "onComplete", "void", Spy.SM_NOARGS)),

            spy.instrument("R4J_RETRY_ERROR")
                .onEnter(spy.fetchArg(CONTEXT, 0), before(dyn))
                .onError(failed(dyn), recorder.record())
                .include(
                    spy.byMethod(Spy.AC_PUBLIC, CONTEXT_CLASS, "onError", "void", "java.lang.Exception"),
                    spy.byMethod(Spy.AC_PUBLIC, CONTEXT_CLASS, "onRuntimeError", "void",
                        "java.lang.RuntimeException")));
    }

    private static SpyProcessor completed(Dyn dyn) {
        return rec -> {
            Object context = rec.get(CONTEXT);
            Integer failures = failures(dyn, context);
            Integer max = maxAttempts(dyn, context);
            if (failures != null && max != null) {
                if (failures < max) {
                    record(dyn, rec, context, failures + 1, RetryRecorder.SUCCESS);
                } else {
                    record(dyn, rec, context, failures, RetryRecorder.EXHAUSTED);
                }
            }
            return rec;
        };
    }

    /**
     * The context throws at the end of an operation whose results were retried in vain. With attempts left it is an
     * event consumer of the application that threw, which counts as one more failed attempt.
     */
    private static SpyProcessor refused(Dyn dyn) {
        return rec -> {
            Object context = rec.get(CONTEXT);
            Integer failures = failures(dyn, context);
            if (spent(dyn, context, failures)) {
                record(dyn, rec, context, failures, RetryRecorder.EXHAUSTED);
            }
            return rec;
        };
    }

    private static SpyProcessor before(Dyn dyn) {
        return rec -> {
            rec.put(BEFORE, failures(dyn, rec.get(CONTEXT)));
            return rec;
        };
    }

    /**
     * With no attempt left before the call, the exception is the one {@code onComplete} threw, which the decorators
     * hand back to the context: the operation is recorded already.
     */
    private static SpyProcessor failed(Dyn dyn) {
        return rec -> {
            Object context = rec.get(CONTEXT);
            Object before = rec.get(BEFORE);
            if (before instanceof Integer && !spent(dyn, context, (Integer) before)) {
                // not the context's own count: it leaves out an exception that is not retried
                record(dyn, rec, context, (Integer) before + 1, RetryRecorder.EXHAUSTED);
            }
            return rec;
        };
    }

    private static void record(Dyn dyn, Map<String, Object> rec, Object context, int attempts, String outcome) {
        rec.put(RetryRecorder.F_SYSTEM, RetryRecorder.RESILIENCE4J);
        rec.put(RetryRecorder.F_NAME, dyn.get(retry(dyn, context), "name"));
        rec.put(RetryRecorder.F_ATTEMPTS, attempts);
        rec.put(RetryRecorder.F_OUTCOME, outcome);
    }

    private static boolean spent(Dyn dyn, Object context, Integer failures) {
        Integer max = maxAttempts(dyn, context);
        return failures != null && max != null && failures >= max;
    }

    private static Integer failures(Dyn dyn, Object context) {
        return number(context != null ? dyn.field(context, "numOfAttempts") : null);
    }

    private static Integer maxAttempts(Dyn dyn, Object context) {
        Object retry = context != null ? retry(dyn, context) : null;
        return number(retry != null ? dyn.field(retry, "maxAttempts") : null);
    }

    /** The {@code RetryImpl} the context belongs to. */
    private static Object retry(Dyn dyn, Object context) {
        return dyn.field(context, "this$0");
    }

    private static Integer number(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : null;
    }
}
