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

package com.jitlogic.zorka.instrument.jdbc;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.sql.SqlModule;

/**
 * H2 database driver (Module {@code jdbc/h2}). The SQL of a prepared statement is {@code sqlStatement} in H2 1.4
 * and {@code command.sql} in H2 2.x, whichever is there.
 */
public class H2Module extends AgentModule {

    public H2Module(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SqlModule sql = ctx.require(SqlModule.class);
        TracerModule tracer = ctx.require(TracerModule.class);

        spy.add(sql.instrumentStmt("H2_SQL_1", "h2database", SqlModule.DbValue.URL, "${THIS.conn.url}")
            .include(spy.byMethod(Spy.AC_PUBLIC, "org.h2.jdbc.JdbcStatement", "execut*", null, "String")));

        spy.add(sql.instrumentPStmt("H2_SQL_2", "h2database", SqlModule.DbValue.URL,
            "${THIS.conn.url}", "${THIS.sqlStatement|THIS.command.sql}")
            .include(
                spy.byMethod("org.h2.jdbc.JdbcPreparedStatement", "execut*"),
                spy.byMethod("org.h2.jdbc.JdbcCallableStatement", "execut*")));

        if (tracer.traceEnabled()) {
            ctx.tracer().exclude("org.h2.**");
        }
    }
}
