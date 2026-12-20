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
import com.jitlogic.zorka.instrument.sql.SqlModule;

/** IBM WebSphere JDBC adapter (Module {@code jdbc/wasjdbc}). */
public class WasjdbcModule extends AgentModule {

    public WasjdbcModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SqlModule sql = ctx.require(SqlModule.class);

        spy.add(sql.instrumentStmt("WASJDBC_SQL_1", "other_sql", SqlModule.DbValue.POOL,
            "${THIS.dsConfig.value.jndiName}")
            .include(spy.byMethod(Spy.AC_PUBLIC, "com.ibm.ws.rsadapter.jdbc.**", "execut*", null, "String")));

        spy.add(sql.instrumentPStmt("WASJDBC_SQL_2", "other_sql", SqlModule.DbValue.POOL,
            "${THIS.dsConfig.value.jndiName}", "${THIS.sql}")
            .include(spy.byMethod(Spy.AC_PUBLIC, "com.ibm.ws.rsadapter.jdbc.**", "execut*", null, Spy.SM_NOARGS)));
    }
}
