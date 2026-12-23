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
package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/**
 * Apache Camel routes and endpoint sends (Module {@code apache/camel}, Probe Group {@code camel}); the Probes are
 * described in {@link CamelProbes}. With {@code tracer = no} only the metric {@code integration.route.duration} is
 * taken.
 */
public class CamelModule extends AgentModule {

    /** Probe Group of the Camel Probes. */
    public static final String GROUP = "camel";

    public CamelModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        CamelProbes probes = new CamelProbes(ctx, group.metrics(), tm);

        group.add(probes.route(), probes.complete());
        if (tm.traceEnabled()) {
            group.add(probes.endpoint());
        }

        ZabbixModule.tagMetadata(ctx, "CAMEL");
    }
}
