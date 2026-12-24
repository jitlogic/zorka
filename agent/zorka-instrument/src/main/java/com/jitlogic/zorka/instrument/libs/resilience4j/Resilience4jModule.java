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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.libs.BreakerMetrics;
import com.jitlogic.zorka.instrument.spring.resilience.RetryRecorder;

/**
 * Resilience4j 2.0.2 to 2.4.0 (Module {@code libs/resilience4j}, Probe Group {@code resilience}): the circuit
 * breakers ({@link CircuitBreakerProbes}), the retried operations ({@link Resilience4jRetryProbes}), the semaphore
 * bulkheads ({@link BulkheadProbes}) and the rate limiters ({@link RateLimiterProbes}). Nothing is registered on the
 * application's objects: no event consumer, no wrapper.
 */
public class Resilience4jModule extends AgentModule {

    private final BreakerCalls calls = new BreakerCalls();

    public Resilience4jModule(ModuleContext ctx) {
        super(ctx);
        ProbeGroup group = ctx.group(BreakerMetrics.GROUP);
        new CircuitBreakerProbes(ctx, group, calls).register();
        Resilience4jRetryProbes.register(ctx, group, new RetryRecorder(ctx, group));
        BulkheadProbes.register(ctx, group);
        RateLimiterProbes.register(ctx, group);
    }

    /** @return true when this thread has no protected call open */
    boolean idle() {
        return calls.idle();
    }
}
