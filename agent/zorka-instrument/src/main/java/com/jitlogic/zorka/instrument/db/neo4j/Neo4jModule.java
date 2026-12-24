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
package com.jitlogic.zorka.instrument.db.neo4j;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbParams;

/**
 * Neo4j (Module {@code db/neo4j}, Probe Group {@code neo4j}): every query of the Neo4j Java driver 5.13 to 6.3 is a
 * {@code db} Async Span, from the run call to the server's answer to it, and one call of
 * {@code db.client.operation.duration}; a query made by a method of Spring Data Neo4j's template names that method
 * ({@link Neo4jProbes}). Records and result summaries are never read. Parameter values are recorded only with
 * {@code sql.params=yes}; without it they are not read, and the messages of the driver's exceptions, which may quote
 * them, are left out.
 *
 * <p>With {@code tracer = no} no Probe is registered: duration and count come from the Async Span.</p>
 */
public class Neo4jModule extends AgentModule {

    /** Probe Group of the Neo4j Probes. */
    public static final String GROUP = "neo4j";

    private static final String DRIVER = "org.neo4j.driver.";
    private static final String BOLT = "org.neo4j.bolt.";

    public Neo4jModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group(GROUP);
        DbMetrics.Operations operations = DbMetrics.operations(group.metrics());
        if (!tm.traceEnabled()) {
            ctx.log().info("Neo4j Probes need the tracer (tracer = yes): none registered.");
        } else if (group.enabled()) {
            if (!DbParams.enabled(ctx.config())) {
                tm.hideMessagesIf(Neo4jModule::ofDriver);
            }
            new Neo4jProbes(ctx, operations, tm.dtraceEnabled()).register(group);
        }
    }

    private static boolean ofDriver(Throwable t) {
        String name = t.getClass().getName();
        return name.startsWith(DRIVER) || name.startsWith(BOLT);
    }
}
