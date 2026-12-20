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

/** IBM DB2 driver (Module {@code jdbc/db2}). */
public class Db2Module extends AgentModule {

    public Db2Module(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SqlModule sql = ctx.require(SqlModule.class);
        TracerModule tracer = ctx.require(TracerModule.class);

        spy.add(sql.instrumentStmt("DB2_SQL_1", "ibm.db2", SqlModule.DbValue.NONE, null)
            .include(spy.byMethod(Spy.AC_PUBLIC, "com.ibm.db2.jcc**", "execut*", null, "String")));

        spy.add(sql.instrumentPStmt("DB2_SQL_2", "ibm.db2", SqlModule.DbValue.NONE, null, "${THIS.Gb}")
            .include(spy.byMethod(Spy.AC_PUBLIC, "com.ibm.db2.jcc.c.lh", "execut*", null, Spy.SM_NOARGS)));

        spy.add(sql.instrumentPStmt("DB2_SQL_3", "ibm.db2", SqlModule.DbValue.NONE, null, "${THIS.Uc}")
            .include(spy.byMethod(Spy.AC_PUBLIC, "com.ibm.db2.jcc.am.um", "execut*", null, Spy.SM_NOARGS)));

        if (tracer.traceEnabled()) {
            ctx.tracer().exclude("com.ibm.db2.**");
        }
    }
}
