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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * The Probes of {@code @ConcurrencyLimit} of Spring Framework 7.0.4 and later: the calls in progress of each throttle,
 * the time a call waits to be admitted, and the decisions. Metrics only.
 *
 * <p>A throttle of the annotation is a {@code ConcurrencyThrottleSupport} with a field {@code identifier}. The same
 * class serves the throttles of executors, which have none: they are left alone.</p>
 */
final class ConcurrencyLimitProbes {

    private static final String SUPPORT = "org.springframework.util.ConcurrencyThrottleSupport";
    private static final String INTERCEPTOR = "org.springframework.resilience.annotation"
        + ".ConcurrencyLimitBeanPostProcessor$ResilienceConcurrencyThrottleInterceptor";

    private static final String NAME = "concurrency_limit.name";
    private static final String OUTCOME = "concurrency_limit.outcome";
    private static final String PERMITTED = "permitted";
    private static final String REJECTED = "rejected";

    private static final String THIS = "THIS";
    private static final String ERR = "ERR";

    private final Spy spy;
    private final Dyn dyn;

    private ConcurrencyLimitProbes(ModuleContext ctx) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
    }

    static void register(ModuleContext ctx, ProbeGroup group) {
        new ConcurrencyLimitProbes(ctx).register(group);
    }

    private void register(ProbeGroup group) {
        GaugeSet throttles = group.metrics().gaugeSet("concurrency_limit", NAME)
            .gauge("concurrency_limit.in_progress", "{call}", null, ".concurrencyCount");
        CallMetric wait = group.metrics().call("concurrency_limit.wait.duration", "s",
            "concurrency_limit.wait.duration", NAME);
        CounterMetric calls = group.metrics().counter("concurrency_limit.calls", "{call}", "concurrency_limit.calls",
            NAME, OUTCOME);

        group.add(
            // the constructor of the rejecting subclass runs this one too
            spy.instrument("FW_LIMIT_INIT")
                .onReturn(spy.fetchArg(THIS, 0), named(), spy.trackState(throttles, THIS, NAME))
                .include(spy.byMethod(0, INTERCEPTOR, "<init>", null)),

            spy.instrument("FW_LIMIT_ACQUIRE")
                .onEnter(spy.fetchArg(THIS, 0), named())
                .onReturn(outcome(PERMITTED))
                .onError(spy.fetchError(ERR), outcome(REJECTED))
                .onSubmit(spy.callStats(wait, "T", NAME), spy.count(calls, NAME, OUTCOME))
                .include(spy.byMethod(0, SUPPORT, "beforeAccess", "void", Spy.SM_NOARGS)));
    }

    /** Puts the name of the throttle; drops the record of a throttle that has none. */
    private SpyProcessor named() {
        return rec -> {
            Object throttle = rec.get(THIS);
            // a miss of a path is silent: most throttles of executors have no such field
            Object identifier = throttle != null ? dyn.get(throttle, ".identifier") : null;
            if (!(identifier instanceof String) || ((String) identifier).isEmpty()) {
                return null;
            }
            rec.put(NAME, ResilienceNames.simple((String) identifier));
            return rec;
        };
    }

    private static SpyProcessor outcome(String outcome) {
        return rec -> {
            rec.put(OUTCOME, outcome);
            Object error = rec.get(ERR);
            if (error != null) {
                rec.put(Spy.ERROR_TYPE, error.getClass().getName());
            }
            return rec;
        };
    }
}
