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

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Map;

/**
 * What every retry library's Probe does with a finished operation. A Probe puts the four {@code F_} fields into its
 * record and ends its exit stage with {@link #record()}.
 */
public final class RetryRecorder {

    /** Values of {@link #F_SYSTEM}. */
    public static final String SPRING_RETRY = "spring.retry";
    public static final String SPRING_FRAMEWORK = "spring.framework";
    public static final String RESILIENCE4J = "resilience4j";

    /** Values of {@link #F_OUTCOME}. */
    public static final String SUCCESS = "success";
    public static final String EXHAUSTED = "exhausted";
    public static final String RECOVERED = "recovered";

    /** The library, a non-empty String. */
    public static final String F_SYSTEM = "RETRY_SYSTEM";
    /** The operation's name, a non-empty String of bounded values. */
    public static final String F_NAME = "RETRY_NAME";
    /** The attempts with the first one, an {@code Integer} of 1 or more. */
    public static final String F_ATTEMPTS = "RETRY_ATTEMPTS";
    /** {@link #SUCCESS}, {@link #EXHAUSTED} or {@link #RECOVERED}. */
    public static final String F_OUTCOME = "RETRY_OUTCOME";

    private final CounterMetric calls;
    private final CounterMetric attempts;
    private final SpyProcessor record;

    /** @param group the group the metrics belong to */
    public RetryRecorder(ModuleContext ctx, ProbeGroup group) {
        this.calls = group.metrics().counter("retry.calls", "{call}", "retry.calls",
            "retry.system", "retry.name", "retry.outcome");
        this.attempts = group.metrics().counter("retry.attempts", "{attempt}", "retry.attempts",
            "retry.system", "retry.name");
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // a subchain whose first member returns null leaves the record as it was
        this.record = spy.subchain(valid(), count(),
            tracer.attr("retry.system", F_SYSTEM),
            tracer.attr("retry.name", F_NAME),
            tracer.attr("retry.attempts", F_ATTEMPTS),
            tracer.attr("retry.outcome", F_OUTCOME));
    }

    /**
     * For an exit stage: counts the operation the record's fields describe and puts them on the nearest enclosing
     * Span, if there is one. With a field missing or invalid it does nothing.
     */
    public SpyProcessor record() {
        return record;
    }

    private SpyProcessor valid() {
        return rec -> {
            Object outcome = rec.get(F_OUTCOME);
            Object count = rec.get(F_ATTEMPTS);
            boolean valid = named(rec, F_SYSTEM) && named(rec, F_NAME)
                && count instanceof Integer && (Integer) count >= 1
                && (SUCCESS.equals(outcome) || EXHAUSTED.equals(outcome) || RECOVERED.equals(outcome));
            return valid ? rec : null;
        };
    }

    private static boolean named(Map<String, Object> rec, String field) {
        Object value = rec.get(field);
        return value instanceof String && !((String) value).isEmpty();
    }

    private SpyProcessor count() {
        return rec -> {
            String system = (String) rec.get(F_SYSTEM);
            String name = (String) rec.get(F_NAME);
            calls.add(1, system, name, (String) rec.get(F_OUTCOME));
            attempts.add((Integer) rec.get(F_ATTEMPTS), system, name);
            return rec;
        };
    }
}
