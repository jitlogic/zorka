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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Probes of the group {@code jdbc}, over {@code java.sql} and {@code javax.sql} interfaces, so any driver and any pool
 * is covered; by class name these Probes hook only two classes that declare such a method without the interface
 * ({@link #SQLITE_STATEMENT} and Tomcat JDBC's {@code DataSourceProxy}) and {@link #SQLITE_CONFIG}, whose statements
 * are not to be seen ({@link JdbcParamsProbes} and {@link JdbcRowsProbes} hook further ones of sqlite-jdbc). The
 * Span Probes ({@code JDBC_EXEC*}, {@code JDBC_TX}) share the re-entry guard {@code jdbc}: the outermost call of a
 * thread (usually on the pool's proxy) is the one Span and the one call of {@code db.client.operation.duration}. The
 * others only keep {@link JdbcStatements}: connection data is read when a connection is returned and SQL when a
 * statement is, so an execution costs one lookup.
 *
 * <p>Record fields of the Span Probes: {@code THIS}, {@code SQL} (text or null), {@code STMT}
 * ({@link StatementInfo}; null on {@code JDBC_TX}), {@code JDBC_TX} ({@code Boolean.TRUE}, on {@code JDBC_TX} only),
 * {@code ROWS} (what an execution returned), {@code ERR}.</p>
 */
final class JdbcProbes {

    /** Name of the Probe Group and of the re-entry guard of the Span Probes. */
    static final String GROUP = "jdbc";

    private static final String BATCH_GUARD = "jdbc.batch";

    private static final String STATEMENT = "java.sql.Statement";
    /**
     * sqlite-jdbc declares its calls with SQL (and {@code executeBatch}, {@code clearBatch}) in this class, which
     * names no {@code java.sql} interface, only its subclass does: hooked by name, or a statement without a pool
     * around it is not seen.
     */
    static final String SQLITE_STATEMENT = "org.sqlite.jdbc3.JDBC3Statement";
    /**
     * Its {@code apply} sets a new connection up with {@code PRAGMA}s through {@link #SQLITE_STATEMENT}, one of which
     * is the key of an encrypted database.
     */
    private static final String SQLITE_CONFIG = "org.sqlite.SQLiteConfig";
    private static final String CONNECTION = "java.sql.Connection";
    private static final String[] EXECUTE = {"execute", "executeQuery", "executeUpdate", "executeLargeUpdate"};

    /** By name: {@code java.sql} is not visible to classes of the bootstrap loader since JDK 9. */
    private static final TypeCheck SQL_EXCEPTION = TypeCheck.of("java.sql.SQLException");

    /** Private record fields: batch size of a Span, what {@link CallNesting#enter} returned. */
    private static final String BATCH_SIZE = "BATCH_SIZE";
    private static final String BEFORE = "BEFORE";

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final boolean trace;
    private final JdbcStatements statements;
    private final List<SpyDefArg> spanBegin = new ArrayList<SpyDefArg>();
    private final List<SpyProcessor> executeReturn;
    private final SpyDefArg[] submit;
    private final CallNesting connecting = new CallNesting();
    private final CallNesting preparing = new CallNesting();

    /**
     * Registers the Probes.
     *
     * @param spanEnter     run on ENTER of every Span Probe, after its attributes are set; only with tracing on
     * @param executeReturn run on RETURN of the three execute Probes, which then also fetch {@code RET}
     * @param afterStats    run in SUBMIT of every Span Probe after the metric; null for none
     */
    JdbcProbes(ModuleContext ctx, ProbeGroup group, JdbcStatements statements, List<SpyProcessor> spanEnter,
               List<SpyProcessor> executeReturn, SpyProcessor afterStats) {
        TracerModule tm = ctx.require(TracerModule.class);
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.trace = tm.traceEnabled();
        this.statements = statements;
        this.executeReturn = new ArrayList<SpyProcessor>(executeReturn);
        if (trace) {
            spanBegin.add(tracer.begin(TraceTypes.DB, tm.minTraceTime()));
            spanBegin.add(tracer.formatAttrs(ctx.agentAttrs()));
            if (tm.dtraceEnabled()) {
                spanBegin.add(tracer.injectContext(Tracer.DFK_CLIENT, null, null));
            }
            spanBegin.add((SpyProcessor) this::attributes);
            spanBegin.addAll(spanEnter);
        }
        SpyProcessor stats = DbMetrics.operations(group.metrics()).stats(spy, "T");
        this.submit = afterStats != null ? new SpyDefArg[]{stats, afterStats} : new SpyDefArg[]{stats};

        group.add(
            execution("JDBC_EXEC_SQL", this::executeSql, spy.fetchArg("THIS", 0), spy.fetchArg("SQL", 1))
                .include(statementMethods(EXECUTE, "String")),
            execution("JDBC_EXEC", this::executePrepared, spy.fetchArg("THIS", 0))
                .include(methods(STATEMENT, EXECUTE, Spy.SM_NOARGS)),
            execution("JDBC_EXEC_BATCH", this::executeBatch, spy.fetchArg("THIS", 0))
                .include(statementMethods(new String[]{"executeBatch", "executeLargeBatch"}, Spy.SM_NOARGS)),
            span("JDBC_TX", this::transaction, spy.fetchArg("THIS", 0), spy.get("TX", ".CTX", "methodName"))
                .onError(error())
                .include(methods(CONNECTION, new String[]{"commit", "rollback"}, Spy.SM_NOARGS)));

        group.add(
            batch("JDBC_ADD_BATCH", this::addBatch, spy.fetchArg("THIS", 0))
                .include(methods(STATEMENT, new String[]{"addBatch"}, Spy.SM_NOARGS)),
            batch("JDBC_ADD_BATCH_SQL", this::addBatch, spy.fetchArg("THIS", 0), spy.fetchArg("SQL", 1))
                .include(statementMethods(new String[]{"addBatch"}, "String")),
            batch("JDBC_CLEAR_BATCH", this::clearBatch, spy.fetchArg("THIS", 0))
                .include(statementMethods(new String[]{"clearBatch"}, Spy.SM_NOARGS)));

        // holds the guard of the Span Probes, so the statements inside are inner calls: no Span, no SQL text
        group.add(spy.instrument("JDBC_SQLITE_SETUP").guard(GROUP)
            .include(spy.byMethod(Spy.AC_PUBLIC, SQLITE_CONFIG, "apply", null)));

        group.add(
            mapping("JDBC_PREPARE", preparing, this::statementReturned, spy.fetchArg("THIS", 0), spy.fetchArg("SQL", 1))
                .include(methods(CONNECTION, new String[]{"prepareStatement", "prepareCall"}, "String")),
            mapping("JDBC_CREATE_STMT", preparing, this::statementReturned, spy.fetchArg("THIS", 0))
                .include(methods(CONNECTION, new String[]{"createStatement"})),
            mapping("JDBC_CONNECT", connecting, this::connected, spy.fetchArg("URL", 1))
                .include(methods("java.sql.Driver", new String[]{"connect"}, "String", "java.util.Properties")),
            mapping("JDBC_DS_CONNECT", connecting, this::dataSourceConnected, spy.fetchArg("THIS", 0))
                .include(methods("javax.sql.DataSource", new String[]{"getConnection"}))
                // declares getConnection without the interface, which only its subclass DataSource has
                .include(spy.byMethod(Spy.AC_PUBLIC, "org.apache.tomcat.jdbc.pool.DataSourceProxy", "getConnection",
                    null)));
    }

    /** Matchers of exact method names, so that a driver's own {@code executeWithFlags} is not taken for one. */
    private SpyMatcher[] methods(String iface, String[] names, String... args) {
        SpyMatcher[] ret = new SpyMatcher[names.length];
        for (int i = 0; i < names.length; i++) {
            ret[i] = spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, iface, names[i], null, args);
        }
        return ret;
    }

    /** {@link #methods} of {@code Statement}, and the same ones of {@link #SQLITE_STATEMENT}. */
    private SpyMatcher[] statementMethods(String[] names, String args) {
        List<SpyMatcher> ret = new ArrayList<SpyMatcher>(Arrays.asList(methods(STATEMENT, names, args)));
        for (String name : names) {
            ret.add(spy.byMethod(Spy.AC_PUBLIC, SQLITE_STATEMENT, name, null, args));
        }
        return ret.toArray(new SpyMatcher[0]);
    }

    // Span Probes

    /** @param describe sets {@code STMT}, {@code SQL}, {@code BATCH_SIZE} and the metric's fields */
    private SpyDefinition span(String name, SpyProcessor describe, SpyDefArg... fetch) {
        List<SpyDefArg> enter = new ArrayList<SpyDefArg>(Arrays.asList(fetch));
        enter.add(describe);
        enter.addAll(spanBegin);
        return spy.instrument(name).guard(GROUP).onEnter(enter.toArray(new SpyDefArg[0])).onSubmit(submit);
    }

    private SpyDefinition execution(String name, SpyProcessor describe, SpyDefArg... fetch) {
        boolean batch = "JDBC_EXEC_BATCH".equals(name);
        List<SpyDefArg> ret = new ArrayList<SpyDefArg>();
        ret.add(spy.fetchRetVal("ROWS"));
        if (!executeReturn.isEmpty()) {
            ret.add(spy.fetchRetVal("RET"));
        }
        List<SpyDefArg> err = new ArrayList<SpyDefArg>(Arrays.asList(error()));
        if (batch) {
            SpyProcessor reset = this::clearBatch;
            ret.add(reset);
            err.add(reset);
        }
        if (trace) {
            ret.add((SpyProcessor) this::affectedRows);
        }
        ret.addAll(executeReturn);
        return span(name, describe, fetch).onReturn(ret.toArray(new SpyDefArg[0]))
            .onError(err.toArray(new SpyDefArg[0]));
    }

    private Map<String, Object> executeSql(Map<String, Object> rec) {
        StatementInfo info = statements.resolve(rec.get("THIS"));
        rec.put("STMT", info);
        Object sql = rec.get("SQL");
        return labels(rec, info.connection(), DbOperations.of(sql instanceof String ? (String) sql : null));
    }

    private Map<String, Object> executePrepared(Map<String, Object> rec) {
        StatementInfo info = statements.resolve(rec.get("THIS"));
        rec.put("STMT", info);
        rec.put("SQL", info.sql());
        return labels(rec, info.connection(), info.operation());
    }

    private Map<String, Object> executeBatch(Map<String, Object> rec) {
        StatementInfo info = statements.resolve(rec.get("THIS"));
        rec.put("STMT", info);
        rec.put("SQL", info.batchText());
        if (info.batchCount() >= 2) {
            rec.put(BATCH_SIZE, info.batchCount());
        }
        return labels(rec, info.connection(), info.batchOperation());
    }

    private Map<String, Object> transaction(Map<String, Object> rec) {
        rec.put("JDBC_TX", Boolean.TRUE);
        ConnectionInfo c = statements.connection(rec.get("THIS"));
        return labels(rec, c != null ? c : ConnectionInfo.UNKNOWN,
            "commit".equals(rec.get("TX")) ? DbOperations.COMMIT : DbOperations.ROLLBACK);
    }

    private static Map<String, Object> labels(Map<String, Object> rec, ConnectionInfo c, String operation) {
        rec.put("CONN", c);
        rec.put(DbMetrics.SYSTEM, c.system());
        rec.put(DbMetrics.NAMESPACE, c.namespace());
        rec.put(DbMetrics.SERVER, c.address());
        rec.put(DbMetrics.OPERATION, operation);
        return rec;
    }

    private Map<String, Object> attributes(Map<String, Object> rec) {
        ConnectionInfo c = (ConnectionInfo) rec.get("CONN");
        tracer.newAttr("db.system.name", c.system());
        attribute("db.namespace", c.namespace());
        attribute("server.address", c.address());
        attribute("server.port", c.port());
        tracer.newAttr("db.operation.name", rec.get(DbMetrics.OPERATION));
        attribute("db.query.text", rec.get("SQL"));
        attribute("db.operation.batch.size", rec.get(BATCH_SIZE));
        return rec;
    }

    private void attribute(String name, Object value) {
        if (value != null) {
            tracer.newAttr(name, value);
        }
    }

    /** {@code db.response.affected_rows}: the update count returned, or the sum of the counts of a batch. */
    private Map<String, Object> affectedRows(Map<String, Object> rec) {
        Object ret = rec.get("ROWS");
        long rows = -1;
        if (ret instanceof Integer || ret instanceof Long) {
            rows = ((Number) ret).longValue();
        } else if (ret instanceof int[]) {
            for (int n : (int[]) ret) {
                rows = add(rows, n);
            }
        } else if (ret instanceof long[]) {
            for (long n : (long[]) ret) {
                rows = add(rows, n);
            }
        }
        if (rows >= 0) {
            tracer.newAttr("db.response.affected_rows", rows);
        }
        return rec;
    }

    /** Skips {@code SUCCESS_NO_INFO} and {@code EXECUTE_FAILED}; the sum stays -1 while no count is known. */
    private static long add(long sum, long n) {
        return n < 0 ? sum : Math.max(sum, 0) + n;
    }

    private SpyDefArg[] error() {
        return new SpyDefArg[]{spy.fetchError("ERR"), (SpyProcessor) this::failed};
    }

    private Map<String, Object> failed(Map<String, Object> rec) {
        Object err = rec.get("ERR");
        String type = err != null ? err.getClass().getName() : null;
        if (type != null) {
            rec.put(Spy.ERROR_TYPE, type);
        }
        if (trace) {
            tracer.newFlags(Tracer.SUBMIT_TRACE);
            attribute("error.type", type);
            if (SQL_EXCEPTION.is(err)) {
                attribute("db.response.status_code", dyn.call(err, "getSQLState"));
            }
        }
        return rec;
    }

    // Batch Probes: the guard makes an addBatch that calls another count once, on the application's statement

    private SpyDefinition batch(String name, SpyProcessor done, SpyDefArg... fetch) {
        return spy.instrument(name).guard(BATCH_GUARD).onEnter(fetch).onReturn(done);
    }

    private Map<String, Object> addBatch(Map<String, Object> rec) {
        Object sql = rec.get("SQL");
        statements.resolve(rec.get("THIS")).addBatch(sql instanceof String ? (String) sql : null);
        return rec;
    }

    private Map<String, Object> clearBatch(Map<String, Object> rec) {
        StatementInfo info = statements.get(rec.get("THIS"));
        if (info != null) {
            info.resetBatch();
        }
        return rec;
    }

    // Mapping Probes: unguarded, as what the driver's call returned is learned by the pool's call around it

    /** Maps the object a call returned. */
    private interface Mapping {
        /** @return its connection's info when known, for the call around this one */
        ConnectionInfo map(Map<String, Object> rec, Object result);
    }

    private SpyDefinition mapping(String name, final CallNesting nesting, final Mapping mapping, SpyDefArg... fetch) {
        SpyDefArg[] enter = Arrays.copyOf(fetch, fetch.length + 1);
        enter[fetch.length] = (SpyProcessor) rec -> {
            rec.put(BEFORE, nesting.enter());
            return rec;
        };
        SpyProcessor returned = rec -> {
            ConnectionInfo own = null;
            try {
                Object result = rec.get("RESULT");
                own = result != null ? mapping.map(rec, result) : null;
            } finally {
                nesting.exit(before(rec), own);
            }
            return rec;
        };
        SpyProcessor failed = rec -> {
            nesting.exit(before(rec), null);
            return rec;
        };
        return spy.instrument(name).onEnter(enter).onReturn(spy.fetchRetVal("RESULT"), returned).onError(failed);
    }

    private static ConnectionInfo before(Map<String, Object> rec) {
        Object before = rec.get(BEFORE);
        return before instanceof ConnectionInfo ? (ConnectionInfo) before : null;
    }

    private ConnectionInfo statementReturned(Map<String, Object> rec, Object statement) {
        Object connection = rec.get("THIS");
        ConnectionInfo info = statements.connection(connection);
        if (info == null) {
            info = preparing.nested();
            // a pool's run-time proxy: its commits and further statements have the data from now on
            statements.mapConnection(connection, info);
        }
        Object sql = rec.get("SQL");
        if (info != null || statements.get(statement) == null) {
            statements.mapStatement(statement, info != null ? info : ConnectionInfo.UNKNOWN,
                sql instanceof String ? (String) sql : null);
        }
        return info;
    }

    private ConnectionInfo connected(Map<String, Object> rec, Object connection) {
        ConnectionInfo info = statements.connection(connection);
        if (info == null) {
            Object url = rec.get("URL");
            info = ConnectionInfo.of(url instanceof String ? (String) url : null);
            statements.mapConnection(connection, info);
        }
        return info;
    }

    private ConnectionInfo dataSourceConnected(Map<String, Object> rec, Object connection) {
        ConnectionInfo info = statements.connection(connection);
        if (info == null) {
            info = connecting.nested();
            if (info == null) {
                info = statements.dataSource(rec.get("THIS"));
            }
            statements.mapConnection(connection, info);
        }
        return info;
    }
}
