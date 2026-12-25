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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.List;
import java.util.Map;

/**
 * Optional Probe Group {@code jdbc.rows}: the rows the application read from each result set, on a fetch Async Span
 * of the result set and on the counter {@code db.client.response.returned_rows}.
 *
 * <p>A fetch begins with the result set an outermost execution of {@link JdbcProbes} returned: that of
 * {@code executeQuery}, or the one the same statement's {@code getResultSet()} hands out afterwards. It ends once,
 * when {@code next()} returns false or the result set is closed. So the result set counted is the one the application
 * holds, a pool's proxy where there is one. One that is neither exhausted nor closed is left to expire: no Span and
 * no rows. Each outermost {@code next()} runs a Probe: two submissions, which allocate a record and a lookup key,
 * one lookup and one increment.</p>
 */
final class JdbcRowsProbes {

    /** Name of the Probe Group. */
    static final String GROUP = "jdbc.rows";

    private static final String RESULT_SET_TYPE = "java.sql.ResultSet";
    private static final TypeCheck RESULT_SET = TypeCheck.of(RESULT_SET_TYPE);

    private static final String RETURNED_ROWS = "db.response.returned_rows";
    /**
     * sqlite-jdbc declares {@code next} in this class, which names no {@code java.sql} interface, only its subclass
     * does (and declares {@code close}): hooked by name, or without a pool a fetch ends with no rows counted. Its
     * {@code getResultSet} is in {@link JdbcProbes#SQLITE_STATEMENT}, another such class.
     */
    private static final String SQLITE_RESULT_SET = "org.sqlite.jdbc3.JDBC3ResultSet";

    /** An open fetch. It refers to no result set, the key it is held by. */
    private static final class Fetch {

        private final ConnectionInfo connection;
        /** One thread at a time reads a result set. */
        private long rows;

        private Fetch(ConnectionInfo connection) {
            this.connection = connection;
        }
    }

    private final Spy spy;
    private final Tracer tracer;
    private final boolean trace;
    private final Map<String, String> agentAttrs;
    private final JdbcStatements statements;
    private final DbMetrics.Rows metric;
    private final WeakIdentityMap<Fetch> fetches = new WeakIdentityMap<Fetch>(JdbcStatements.MAX_ENTRIES);

    /**
     * Registers the Probes and appends their processors to the extension lists of {@link JdbcProbes}.
     *
     * @param spanEnter     the list run on ENTER of every Span Probe
     * @param executeReturn the list run on RETURN of the execute Probes
     */
    JdbcRowsProbes(ModuleContext ctx, ProbeGroup group, JdbcStatements statements, List<SpyProcessor> spanEnter,
                   List<SpyProcessor> executeReturn) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.trace = ctx.require(TracerModule.class).traceEnabled();
        this.agentAttrs = ctx.agentAttrs();
        this.statements = statements;
        this.metric = DbMetrics.rows(group.metrics());

        group.add(
            spy.instrument("JDBC_ROWS_OPEN").guard("jdbc.rows.open")
                .onEnter(spy.fetchArg("THIS", 0))
                .onReturn(spy.fetchRetVal("RET"), (SpyProcessor) this::handedOut)
                .include(method("java.sql.Statement", "getResultSet"),
                    classMethod(JdbcProbes.SQLITE_STATEMENT, "getResultSet")),
            spy.instrument("JDBC_ROWS_NEXT").guard("jdbc.rows.next")
                .onEnter(spy.fetchArg("THIS", 0))
                .onReturn(spy.fetchRetVal("RET"), (SpyProcessor) this::next)
                .include(method(RESULT_SET_TYPE, "next"), classMethod(SQLITE_RESULT_SET, "next")),
            spy.instrument("JDBC_ROWS_CLOSE").guard("jdbc.rows.close")
                .onEnter(spy.fetchArg("THIS", 0), (SpyProcessor) this::closed)
                .include(method(RESULT_SET_TYPE, "close")));

        spanEnter.add(this::executing);
        executeReturn.add(this::executed);
    }

    private SpyMatcher method(String iface, String name) {
        return spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, iface, name, null, Spy.SM_NOARGS);
    }

    private SpyMatcher classMethod(String className, String name) {
        return spy.byMethod(Spy.AC_PUBLIC, className, name, null, Spy.SM_NOARGS);
    }

    /** A driver may ask itself for the result set inside an execution: that is not the earlier execution's. */
    private Map<String, Object> executing(Map<String, Object> rec) {
        Object info = rec.get("STMT");
        if (info instanceof StatementInfo) {
            ((StatementInfo) info).executing();
        }
        return rec;
    }

    private Map<String, Object> executed(Map<String, Object> rec) {
        Object info = rec.get("STMT");
        if (info instanceof StatementInfo) {
            Object sql = rec.get("SQL");
            ((StatementInfo) info).executed(sql instanceof String ? (String) sql : null);
            Object returned = rec.get("RET");
            if (RESULT_SET.is(returned)) {
                open(returned, (StatementInfo) info);
            }
        }
        return rec;
    }

    /** {@code getResultSet()}: only for a statement whose own execution has returned, not a driver's one inside. */
    private Map<String, Object> handedOut(Map<String, Object> rec) {
        StatementInfo info = statements.get(rec.get("THIS"));
        Object returned = rec.get("RET");
        if (info != null && info.isExecuted() && returned != null) {
            open(returned, info);
        }
        return rec;
    }

    private void open(Object resultSet, StatementInfo info) {
        if (fetches.get(resultSet) != null) {
            return;
        }
        ConnectionInfo c = info.connection();
        Fetch fetch = new Fetch(c);
        fetches.put(resultSet, fetch);
        if (fetches.get(resultSet) != fetch || !trace) {
            // the map is full, or there are no Spans
            return;
        }
        tracer.asyncSpanBegin(TraceTypes.DB, resultSet);
        for (Map.Entry<String, String> e : agentAttrs.entrySet()) {
            tracer.asyncSpanAttr(resultSet, e.getKey(), e.getValue());
        }
        // a null value is left out
        tracer.asyncSpanAttr(resultSet, "db.system.name", c.system());
        tracer.asyncSpanAttr(resultSet, "db.namespace", c.namespace());
        tracer.asyncSpanAttr(resultSet, "server.address", c.address());
        tracer.asyncSpanAttr(resultSet, "db.query.text", info.executedSql());
    }

    private Map<String, Object> next(Map<String, Object> rec) {
        Object more = rec.get("RET");
        if (Boolean.TRUE.equals(more)) {
            Fetch fetch = fetches.get(rec.get("THIS"));
            if (fetch != null) {
                fetch.rows++;
            }
        } else if (Boolean.FALSE.equals(more)) {
            end(rec.get("THIS"));
        }
        return rec;
    }

    private Map<String, Object> closed(Map<String, Object> rec) {
        end(rec.get("THIS"));
        return rec;
    }

    private void end(Object resultSet) {
        Fetch fetch = fetches.remove(resultSet);
        if (fetch == null) {
            return;
        }
        if (trace) {
            tracer.asyncSpanAttr(resultSet, RETURNED_ROWS, fetch.rows);
            tracer.asyncSpanEnd(resultSet, null);
        }
        metric.add(fetch.rows, fetch.connection.system(), fetch.connection.namespace());
    }
}
