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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;

/**
 * Retried operations of spring-retry and of Spring Framework 7 (Module {@code spring/resilience}, Probe Group
 * {@code resilience}): {@code retry.*} metrics of each operation and the same facts as attributes of the Span it
 * ran in ({@link RetryRecorder}); and the metrics of {@code @ConcurrencyLimit} ({@link ConcurrencyLimitProbes}).
 * No Span, and nothing is registered on the application's objects.
 */
public class SpringResilienceModule extends AgentModule {

    static final String GROUP = "resilience";

    final RetryRecorder recorder;
    private final FrameworkRetryProbes framework;

    public SpringResilienceModule(ModuleContext ctx) {
        super(ctx);
        ProbeGroup group = ctx.group(GROUP);
        recorder = new RetryRecorder(ctx, group);
        SpringRetryProbes.register(ctx, group, recorder);
        framework = new FrameworkRetryProbes(ctx);
        framework.register(group, recorder);
        ConcurrencyLimitProbes.register(ctx, group);
    }

    /** @return true when no operation of this thread holds a frame of {@link FrameworkRetryProbes} */
    boolean idle() {
        return framework.idle();
    }
}
