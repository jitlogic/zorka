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
package com.jitlogic.zorka.instrument.db.hazelcast;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.db.MapCalls;

/**
 * Hazelcast client (Module {@code db/hazelcast}, Probe Group {@code hazelcast}): a {@code db} Span per operation of an
 * {@code IMap} proxy of {@code com.hazelcast.client} ({@link HazelcastProbes}). Embedded members are not hooked. With
 * {@code tracer = no} nothing is registered.
 */
public class HazelcastModule extends AgentModule {

    /** Name of the Probe Group and of the re-entry guard. */
    public static final String GROUP = "hazelcast";

    public HazelcastModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        if (!tm.traceEnabled()) {
            ctx.log().info("Hazelcast Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        HazelcastProbes.register(ctx, group, new MapCalls(ctx, tm, group, DbSystems.HAZELCAST));
    }
}
