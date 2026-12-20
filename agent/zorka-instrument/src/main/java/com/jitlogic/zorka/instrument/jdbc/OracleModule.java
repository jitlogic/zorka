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

/** Oracle driver (Module {@code jdbc/oracle}). */
public class OracleModule extends AgentModule {

    public OracleModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SqlModule sql = ctx.require(SqlModule.class);
        TracerModule tracer = ctx.require(TracerModule.class);

        spy.add(sql.instrumentStmt("ORACLE_OJDBC6_1", "oracle.db", SqlModule.DbValue.URL,
            "${THIS.connection.metaData.URL}")
            .include(spy.byMethod(0, "oracle.jdbc.driver.OracleStatement", "execute*", null, "String")));

        spy.add(sql.instrumentPStmt("ORACLE_OJDBC6_2", "oracle.db", SqlModule.DbValue.URL,
            "${THIS.connection.metaData.URL}", "${THIS.originalSql}")
            .include(
                spy.byMethod(0, "oracle.jdbc.driver.OraclePreparedStatement", "~execute[^I].*", null,
                    Spy.SM_NOARGS),
                spy.byMethod(0, "oracle.jdbc.driver.OracleCallableStatement", "~execute[^I].*", null,
                    Spy.SM_NOARGS)));

        if (tracer.traceEnabled()) {
            ctx.tracer().exclude("oracle.jdbc.**", "oracle.sql.**");
        }
    }
}
