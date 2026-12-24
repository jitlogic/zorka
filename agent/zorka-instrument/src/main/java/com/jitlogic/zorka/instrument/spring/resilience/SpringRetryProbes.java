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
package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * The Probe of spring-retry (2.0.4–2.0.13). Its {@code RetryTemplate} closes every operation exactly once, for
 * {@code @Retryable} and for a template the application calls itself. A stateful operation ({@code RetryState})
 * returns to the caller after each failed attempt and is not recorded.
 */
final class SpringRetryProbes {

    private static final String RETRY = "org.springframework.retry.";
    private static final String TEMPLATE = RETRY + "support.RetryTemplate";

    private static final String CONTEXT = "SR_CONTEXT";
    private static final String STATE = "SR_STATE";
    private static final String SUCCEEDED = "SR_SUCCEEDED";

    private SpringRetryProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, RetryRecorder recorder) {
        Spy spy = ctx.spy();
        group.add(spy.instrument("SPRING_RETRY_CLOSE")
            .onReturn(spy.fetchArg(CONTEXT, 2), spy.fetchArg(STATE, 3), spy.fetchArg(SUCCEEDED, 4),
                facts(ctx.dyn()), recorder.record())
            .include(spy.byMethod(0, TEMPLATE, "close", "void", RETRY + "RetryPolicy", RETRY + "RetryContext",
                RETRY + "RetryState", "boolean", Spy.SM_NOARGS)));
    }

    /** The record's fields, from the closed context; none for a stateful operation. */
    private static SpyProcessor facts(Dyn dyn) {
        return rec -> {
            Object context = rec.get(CONTEXT);
            if (context == null || rec.get(STATE) != null) {
                return rec;
            }
            Object failures = dyn.call(context, "getRetryCount");
            if (!(failures instanceof Integer)) {
                return rec;
            }
            // a recovered context is exhausted too
            String outcome = isSet(dyn, context, "context.recovered") ? RetryRecorder.RECOVERED
                : isSet(dyn, context, "context.exhausted") || Boolean.FALSE.equals(rec.get(SUCCEEDED))
                ? RetryRecorder.EXHAUSTED : RetryRecorder.SUCCESS;
            Object name = dyn.call(context, "getAttribute", "context.name");
            rec.put(RetryRecorder.F_SYSTEM, RetryRecorder.SPRING_RETRY);
            rec.put(RetryRecorder.F_NAME,
                name instanceof String && !((String) name).isEmpty() ? name : "unnamed");
            // the successful attempt is not among the context's failures
            rec.put(RetryRecorder.F_ATTEMPTS,
                RetryRecorder.SUCCESS.equals(outcome) ? (Integer) failures + 1 : (Integer) failures);
            rec.put(RetryRecorder.F_OUTCOME, outcome);
            return rec;
        };
    }

    private static boolean isSet(Dyn dyn, Object context, String attribute) {
        return Boolean.TRUE.equals(dyn.call(context, "getAttribute", attribute));
    }
}
