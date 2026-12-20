/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.rest;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/**
 * REST settings shared by the web service Modules (Module {@code rest}): {@code rest.*} keys through accessors and
 * the Zabbix tag {@code REST}. It has no spy definitions of its own; it owns the Probe Group {@code jaxrs}
 * ({@link #group()}), which the Modules of JAX-RS servers register their Probes through ({@code jaxrs.instrument}).
 */
public class RestModule extends AgentModule {

    /** Name of the Probe Group of the JAX-RS server Probes. */
    public static final String GROUP = "jaxrs";

    private final ProbeGroup group;
    private final boolean trace;
    private final long traceTime;
    private final boolean stats;

    public RestModule(ModuleContext ctx) {
        super(ctx);
        group = ctx.group(GROUP);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        trace = cfg.bool("rest.trace", tm.traceEnabled());
        traceTime = cfg.longValue("rest.trace.time", tm.minTraceTime());
        stats = cfg.bool("rest.stats", true);
        cfg.obsolete("rest.stats.mbean", "REST statistics are the metric jaxrs.server.request.duration");

        ZabbixModule.tagMetadata(ctx, "REST");
    }

    /** @return the Probe Group {@code jaxrs}, which the JAX-RS server Probes are registered through */
    public ProbeGroup group() {
        return group;
    }

    /** @return true when REST calls are traced ({@code rest.trace}, default: the tracer is on) */
    public boolean trace() {
        return trace;
    }

    /** @return minimum trace time in <b>milliseconds</b> ({@code rest.trace.time}, default {@code tracer.min.trace.time}) */
    public long traceTime() {
        return traceTime;
    }

    /** @return true when REST statistics are kept ({@code rest.stats}, default yes) */
    public boolean stats() {
        return stats;
    }
}
