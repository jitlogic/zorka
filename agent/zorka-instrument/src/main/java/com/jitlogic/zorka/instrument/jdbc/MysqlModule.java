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

/** MySQL Connector/J 5 driver (Module {@code jdbc/mysql}). */
public class MysqlModule extends AgentModule {

    public MysqlModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SqlModule sql = ctx.require(SqlModule.class);
        TracerModule tracer = ctx.require(TracerModule.class);

        spy.add(sql.instrumentStmt("MYSQL_1", "mysql", SqlModule.DbValue.NAME, "${THIS.connection.database}")
            .include(spy.byMethod(Spy.AC_PUBLIC, "com.mysql.jdbc.StatementImpl", "execut*", null, "String")));

        spy.add(sql.instrumentPStmt("MYSQL_2", "mysql", SqlModule.DbValue.NAME,
            "${THIS.connection.database}", "${THIS.originalSql}")
            .include(
                spy.byMethod("com.mysql.jdbc.PreparedStatement", "execut*"),
                spy.byMethod("com.mysql.jdbc.JDBC4PreparedStatement", "execut*"),
                spy.byMethod("com.mysql.jdbc.CallableStatement", "execut*"),
                spy.byMethod("com.mysql.jdbc.JDBC4CallableStatement", "execut*"),
                spy.byMethod("com.mysql.jdbc.ServerPreparedStatement", "execut*"),
                spy.byMethod("com.mysql.jdbc.JDBC4ServerPreparedStatement", "execut*")));

        if (tracer.traceEnabled()) {
            ctx.tracer().exclude("com.mysql.**");
        }
    }
}
