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

/**
 * The Probes of Resilience4j's semaphore Bulkhead: the permits it has left and its decisions. Metrics only.
 * {@code tryAcquirePermission} is the only decision: {@code acquirePermission} calls it once. The thread-pool
 * Bulkhead has no permits and is not covered.
 */
final class BulkheadProbes {

    private static final String BULKHEAD = "io.github.resilience4j.bulkhead.internal.SemaphoreBulkhead";

    private static final String NAME = "bulkhead.name";
    private static final String OUTCOME = "bulkhead.outcome";

    private BulkheadProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group) {
        Spy spy = ctx.spy();
        Dyn dyn = ctx.dyn();
        GaugeSet bulkheads = group.metrics().gaugeSet("bulkhead", NAME)
            .gauge("bulkhead.available_permits", "{permit}", null, "metrics", "availableConcurrentCalls");
        CounterMetric calls = group.metrics().counter("bulkhead.calls", "{call}", "bulkhead.calls", NAME, OUTCOME);

        group.add(
            // the constructors chain: tracking the same object again does nothing
            spy.instrument("R4J_BULKHEAD_INIT")
                .onReturn(spy.fetchArg(LimiterSupport.THIS, 0), LimiterSupport.named(dyn, NAME),
                    spy.trackState(bulkheads, LimiterSupport.NAMED, NAME))
                .include(spy.byMethod(0, BULKHEAD, "<init>", null)),

            // no guard: an event consumer of the application may ask a second bulkhead inside the first one's call
            spy.instrument("R4J_BULKHEAD_TRY")
                .onReturn(spy.fetchArg(LimiterSupport.THIS, 0), spy.fetchRetVal(LimiterSupport.RESULT),
                    LimiterSupport.decided(dyn, NAME, OUTCOME))
                .onSubmit(spy.count(calls, NAME, OUTCOME))
                .include(spy.byMethod(Spy.AC_PUBLIC, BULKHEAD, "tryAcquirePermission", "boolean", Spy.SM_NOARGS)));
    }
}
