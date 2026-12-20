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
package com.jitlogic.zorka.instrument.soap;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/**
 * SOAP settings shared by the web service Modules (Module {@code soap}): {@code soap.*} keys through accessors, and the
 * Zabbix tag {@code SOAP}. It has no spy definitions of its own; it owns the Probe Group {@code soap}
 * ({@link #group()}), which the Modules of SOAP servers and clients register their Probes through
 * ({@code soap.instrument}).
 */
public class SoapModule extends AgentModule {

    /** Name of the Probe Group of the SOAP Probes. */
    public static final String GROUP = "soap";

    private final ProbeGroup group;
    private final boolean trace;
    private final long traceTime;
    private final boolean stats;
    private final boolean fetchXmlIn;

    public SoapModule(ModuleContext ctx) {
        super(ctx);
        group = ctx.group(GROUP);
        TracerModule tm = ctx.require(TracerModule.class);
        ModuleConfig cfg = ctx.config();
        trace = cfg.bool("soap.trace", tm.traceEnabled());
        traceTime = cfg.longValue("soap.trace.time", tm.minTraceTime());
        stats = cfg.bool("soap.stats", true);
        cfg.obsolete("soap.stats.mbean", "SOAP statistics are the metric soap.server.request.duration");
        fetchXmlIn = cfg.bool("soap.fetch.xml.in", cfg.bool("soap.fetch.xml", true));

        ZabbixModule.tagMetadata(ctx, "SOAP");
    }

    /** @return the Probe Group {@code soap}, which the SOAP Probes are registered through */
    public ProbeGroup group() {
        return group;
    }

    /** @return true when SOAP calls are traced ({@code soap.trace}, default: the tracer is on) */
    public boolean trace() {
        return trace;
    }

    /** @return minimum trace time in <b>milliseconds</b> ({@code soap.trace.time}, default {@code tracer.min.trace.time}) */
    public long traceTime() {
        return traceTime;
    }

    /** @return true when SOAP statistics are kept ({@code soap.stats}, default yes) */
    public boolean stats() {
        return stats;
    }

    /** @return true when the XML of incoming messages is captured ({@code soap.fetch.xml.in}, default {@code soap.fetch.xml}, yes) */
    public boolean fetchXmlIn() {
        return fetchXmlIn;
    }
}
