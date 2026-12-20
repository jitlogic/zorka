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
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.sql.SqlModule;

/**
 * PostgreSQL driver (Module {@code jdbc/pgsql}). With {@code sql.params} the traces of prepared statements get
 * the statement parameters as attributes {@code db.query.parameter.0}, {@code db.query.parameter.1}, ...
 */
public class PgsqlModule extends AgentModule {

    public PgsqlModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SqlModule sql = ctx.require(SqlModule.class);
        TracerModule tracer = ctx.require(TracerModule.class);

        spy.add(sql.instrumentStmt("PGSQL_1", "postgresql", SqlModule.DbValue.URL, "${THIS.connection.creatingURL}")
            .include(
                spy.byMethod(0, "org.postgresql.jdbc.PgStatement", "execute*", null, "String"),
                spy.byMethod(0, "org.postgresql.jdbc2.AbstractJdbc2Statement", "execute*", null, "String"),
                spy.byMethod(0, "org.postgresql.jdbc3.AbstractJdbc3Statement", "execute*", null, "String")));

        spy.add(sql.instrumentPStmt("PGSQL_2", "postgresql", SqlModule.DbValue.URL,
            "${THIS.connection.creatingURL}", "${THIS.preparedQuery}")
            .include(
                spy.byMethod(0, "org.postgresql.jdbc2.AbstractJdbc2Statement", "execute*", null, Spy.SM_NOARGS),
                spy.byMethod(0, "org.postgresql.jdbc3.AbstractJdbc3Statement", "execute*", null, Spy.SM_NOARGS)));

        SpyDefinition pgsql3 = sql.instrumentPStmt("PGSQL_3", "postgresql", SqlModule.DbValue.URL,
            "${THIS.connection.creatingURL}",
            "${THIS.preparedQuery.query}");
        if (sql.params()) {
            pgsql3 = pgsql3.onSubmit(argsProcessor(ctx.dyn(), ctx.tracer()));
        }
        spy.add(pgsql3.include(
            spy.byMethod(0, "org.postgresql.jdbc.PgPreparedStatement", "execute", null, Spy.SM_NOARGS)));

        if (tracer.traceEnabled()) {
            ctx.tracer().exclude("org.postgresql.**");
        }
    }

    /**
     * Adds the parameters of the executed statement ({@code PgPreparedStatement.preparedParameters}, protected, read
     * with {@code Dyn.field}) to the trace as {@code db.query.parameter.<i>}, i from 0.
     */
    static SpyProcessor argsProcessor(final Dyn dyn, final Tracer tracer) {
        return rec -> {
            Object params = dyn.field(rec.get("THIS"), "preparedParameters");
            if (params != null) {
                PgParameterList list = dyn.as(PgParameterList.class, params);
                int count = list.getParameterCount();
                for (int i = 1; i <= count; i++) {
                    tracer.newAttr("db.query.parameter." + (i - 1), list.toString(i, false));
                }
            }
            return rec;
        };
    }
}
