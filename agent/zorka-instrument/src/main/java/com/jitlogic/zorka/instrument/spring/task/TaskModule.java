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
package com.jitlogic.zorka.instrument.spring.task;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.spring.jobs.JobMetrics;

/**
 * Spring Cloud Task (Module {@code spring/task}, Probe Group {@code jobs}): one {@code job} Span and one record of
 * {@code job.duration} per execution of a task ({@link TaskProbes}).
 */
public class TaskModule extends AgentModule {

    public TaskModule(ModuleContext ctx) {
        super(ctx);
        new TaskProbes(ctx, new JobMetrics(ctx), ctx.require(TracerModule.class)).register();
    }
}
