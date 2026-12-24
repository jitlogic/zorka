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
package com.jitlogic.zorka.instrument.spring.scheduling;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.spring.jobs.JobMetrics;

/**
 * Spring's {@code @Scheduled} (Module {@code spring/scheduling}, Probe Group {@code jobs}): one {@code job} Span and
 * one record of {@code job.duration} per run of a scheduled method ({@link ScheduledProbes}).
 */
public class SchedulingModule extends AgentModule {

    final ScheduledProbes probes;

    public SchedulingModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tracing = ctx.require(TracerModule.class);
        probes = new ScheduledProbes(ctx, new JobMetrics(ctx), tracing);
        probes.register();
    }
}
