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
package com.jitlogic.zorka.instrument.spring.lifecycle;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;

/**
 * Spring Boot's lifecycle and health (Module {@code spring/lifecycle}, Probe Group {@code spring.lifecycle}, Boot
 * 3.0 and newer): the started and ready times, whether the application is ready, its liveness and readiness, and per
 * health contributor the last observed status and the duration of its checks. Metrics, set where Boot passes by;
 * nothing is read off the hooks, nothing is registered with Boot, and the agent never asks for a health. No Span,
 * so it works without the tracer.
 */
public class SpringLifecycleModule extends AgentModule {

    static final String GROUP = "spring.lifecycle";

    public SpringLifecycleModule(ModuleContext ctx) {
        super(ctx);
        ProbeGroup group = ctx.group(GROUP);
        Metrics metrics = group.metrics();
        LifecycleProbes probes = new LifecycleProbes(ctx, group);
        probes.runListeners(
            metrics.gauge("spring.application.started.time", "s", "spring.application.started.time"),
            metrics.gauge("spring.application.ready.time", "s", "spring.application.ready.time"),
            metrics.gauge("spring.application.ready", "{state}", "spring.application.ready"));
        probes.availability(metrics.gauge("spring.application.availability", "{state}",
            "spring.application.availability", "spring.availability.type"));
        probes.health(
            metrics.call("spring.health.check.duration", "s", "spring.health.check.duration",
                "spring.health.contributor"),
            metrics.gauge("spring.health.status", "{state}", "spring.health.status", "spring.health.contributor"));
    }
}
