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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * R2DBC (Module {@code db/r2dbc}, Probe Group {@code r2dbc}): one {@code db} Span per statement of the drivers
 * registered here, a child of the request's Span on whatever thread the statement runs ({@link R2dbcSpans}), the
 * attributes of Spring's {@code DatabaseClient} and {@code R2dbcEntityTemplate}, and the gauges of r2dbc-pool.
 */
public class R2dbcModule extends AgentModule {

    public R2dbcModule(ModuleContext ctx) {
        super(ctx);
        ProbeGroup group = ctx.group("r2dbc");
        new R2dbcPoolProbes(ctx, group).register();
        TracerModule tm = ctx.require(TracerModule.class);
        if (!tm.traceEnabled()) {
            ctx.log().info("R2DBC statement Probes need the tracer (tracer = yes): only the pool gauges are registered.");
            return;
        }
        statements(ctx, group, new R2dbcSpans(ctx, group, tm.dtraceEnabled(), R2dbcSpans.MAX));
    }

    /** Registers the statement Probes. */
    static void statements(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        new R2dbcSpiProbes(ctx, group, spans).register();
        new SpringR2dbcProbes(ctx, group, spans).register();
        new PostgresqlProbes(ctx, group, spans).register();
        new H2Probes(ctx, group, spans).register();
        new MysqlProbes(ctx, group, spans).register();
        new MariadbProbes(ctx, group, spans).register();
        new MssqlProbes(ctx, group, spans).register();
        new OracleProbes(ctx, group, spans).register();
    }
}
