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
 * The Probes of Resilience4j's RateLimiters, the atomic and the semaphore one: the permissions they have left and
 * their decisions. Metrics only.
 *
 * <p>{@code acquirePermission(int)} of both classes and {@code reservePermission(int)} of the atomic one each decide
 * on their own, so no guard is needed. One would be wrong: an event consumer of the application runs inside the
 * hooked method and may ask a second limiter, whose decision counts too.</p>
 */
final class RateLimiterProbes {

    private static final String ATOMIC = "io.github.resilience4j.ratelimiter.internal.AtomicRateLimiter";
    private static final String SEMAPHORE = "io.github.resilience4j.ratelimiter.internal.SemaphoreBasedRateLimiter";

    private static final String NAME = "ratelimiter.name";
    private static final String OUTCOME = "ratelimiter.outcome";

    private RateLimiterProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group) {
        Spy spy = ctx.spy();
        Dyn dyn = ctx.dyn();
        GaugeSet limiters = group.metrics().gaugeSet("ratelimiter", NAME)
            .gauge("ratelimiter.available_permits", "{permit}", null, "metrics", "availablePermissions");
        CounterMetric calls = group.metrics().counter("ratelimiter.calls", "{call}", "ratelimiter.calls",
            NAME, OUTCOME);

        group.add(
            // the constructors chain: tracking the same object again does nothing
            spy.instrument("R4J_RL_INIT")
                .onReturn(spy.fetchArg(LimiterSupport.THIS, 0), LimiterSupport.named(dyn, NAME),
                    spy.trackState(limiters, LimiterSupport.NAMED, NAME))
                .include(spy.byMethod(0, ATOMIC, "<init>", null), spy.byMethod(0, SEMAPHORE, "<init>", null)),

            spy.instrument("R4J_RL_ACQUIRE")
                .onReturn(spy.fetchArg(LimiterSupport.THIS, 0), spy.fetchRetVal(LimiterSupport.RESULT),
                    LimiterSupport.decided(dyn, NAME, OUTCOME))
                .onSubmit(spy.count(calls, NAME, OUTCOME))
                .include(spy.byMethod(Spy.AC_PUBLIC, ATOMIC, "acquirePermission", "boolean", "int"),
                    spy.byMethod(Spy.AC_PUBLIC, ATOMIC, "reservePermission", "long", "int"),
                    spy.byMethod(Spy.AC_PUBLIC, SEMAPHORE, "acquirePermission", "boolean", "int")));
    }
}
