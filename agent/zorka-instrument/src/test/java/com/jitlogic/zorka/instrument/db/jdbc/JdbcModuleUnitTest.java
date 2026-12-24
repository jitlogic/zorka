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

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.Spy;
import org.slf4j.impl.ZorkaLogLevel;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Module {@code jdbc}, by its processor chains: what each Probe records of one call. */
public class JdbcModuleUnitTest {

    private static final String URL = "jdbc:postgresql://u:secret@db1:5432/app?password=secret";

    static final ModuleCatalog CATALOG = ModuleCatalog.of(
        ModuleCatalog.entry("jdbc", JdbcModule.class.getName(), ctx -> new JdbcModule(ctx), "java.sql."),
        ModuleCatalog.entry("tracer", TracerModule.class.getName(), ctx -> new TracerModule(ctx)));

    /** A statement or connection whose text would leak bind values. */
    public static class Fake {
        final Object connection;

        Fake(Object connection) {
            this.connection = connection;
        }

        public Object getConnection() {
            return connection;
        }

        @Override
        public String toString() {
            throw new AssertionError("toString() of an application object");
        }
    }

    private InstrumentFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... props) {
        start(true, props);
    }

    private void start(boolean trace, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(CATALOG).modules("jdbc").tracer(trace);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("T", 1000000L);
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private Map<String, Object> ok(String sdef, Map<String, Object> rec) {
        Map<String, Object> r = f.run(sdef, rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        assertNotNull(sdef, r);
        return r;
    }

    private Map<String, Object> failed(String sdef, Throwable e, Map<String, Object> rec) {
        rec.put("ERR", e);
        Map<String, Object> r = f.run(sdef, rec, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
        assertNotNull(sdef, r);
        return r;
    }

    private Object connect(String url) {
        Object c = new Fake(null);
        ok("JDBC_CONNECT", rec("THIS", new Object(), "URL", url, "RESULT", c));
        return c;
    }

    private Object prepare(Object conn, String sql) {
        Object s = new Fake(conn);
        ok("JDBC_PREPARE", rec("THIS", conn, "SQL", sql, "RESULT", s));
        return s;
    }

    private Object statement(Object conn) {
        Object s = new Fake(conn);
        ok("JDBC_CREATE_STMT", rec("THIS", conn, "RESULT", s));
        return s;
    }

    private void attrs(Object... kv) {
        for (int i = 0; i < kv.length; i += 2) {
            Object v = f.traceAttrs().get(kv[i]);
            assertEquals((String) kv[i], kv[i + 1], v instanceof Integer ? Long.valueOf((Integer) v) : v);
        }
    }

    private void noSecrets() {
        for (Object v : f.traceAttrs().values()) {
            String s = String.valueOf(v);
            assertFalse(s, s.contains("secret") || s.contains("u:") || s.contains("password"));
        }
    }

    // executions

    @Test
    public void statementExecutionIsADbSpanAndOneCall() {
        start();
        Object s = statement(connect(URL));
        ok("JDBC_EXEC_SQL", rec("THIS", s, "SQL", "SELECT * FROM t WHERE a = ?", "ROWS", true));

        assertEquals("db", f.traceType());
        attrs("db.system.name", "postgresql", "db.namespace", "app", "server.address", "db1", "server.port", 5432L,
            "db.query.text", "SELECT * FROM t WHERE a = ?", "db.operation.name", "SELECT",
            "db.response.affected_rows", null, "db.operation.batch.size", null);
        noSecrets();
        assertEquals(1L, f.zabbix("db.client.calls[]"));
        assertEquals(1L, f.zabbix("db.client.calls[postgresql,app,SELECT]"));
    }

    @Test
    public void spansCarryTheAgentAttributes() {
        start("agent.attrs.local.service", "shop");
        Object c = connect(URL);
        ok("JDBC_EXEC_SQL", rec("THIS", statement(c), "SQL", "SELECT 1", "ROWS", true));
        attrs("local.service", "shop");
        Map<String, Object> commit = rec("THIS", c);
        commit.put(".CTX", new com.jitlogic.zorka.core.spy.SpyContext(f.sdefs().get("JDBC_TX"), "x.C", "commit", "()V", 1));
        ok("JDBC_TX", commit);
        attrs("local.service", "shop");
    }

    @Test
    public void preparedExecutionHasThePreparedSqlAndAffectedRows() {
        start();
        Object s = prepare(connect("jdbc:h2:mem:shop;PASSWORD=secret"), "UPDATE t SET a = ?");
        ok("JDBC_EXEC", rec("THIS", s, "ROWS", 3));

        attrs("db.system.name", "h2database", "db.namespace", "shop", "server.address", null, "server.port", null,
            "db.query.text", "UPDATE t SET a = ?", "db.operation.name", "UPDATE", "db.response.affected_rows", 3L);
        ok("JDBC_EXEC", rec("THIS", s, "ROWS", 5000000000L));
        attrs("db.response.affected_rows", 5000000000L);
        assertEquals(2L, f.zabbix("db.client.calls[h2database,shop,UPDATE]"));
    }

    @Test
    public void failedExecutionHasErrorTypeAndSqlState() {
        start();
        Object s = prepare(connect(URL), "INSERT INTO t VALUES (?)");
        Map<String, Object> r = failed("JDBC_EXEC", new SQLException("x", "23505"), rec("THIS", s));

        assertEquals("java.sql.SQLException", r.get(Spy.ERROR_TYPE));
        attrs("error.type", "java.sql.SQLException", "db.response.status_code", "23505");
        assertEquals(1L, f.zabbix("db.client.errors[postgresql]"));

        failed("JDBC_EXEC", new SQLException("x"), rec("THIS", s));
        attrs("error.type", "java.sql.SQLException", "db.response.status_code", null);
        failed("JDBC_EXEC", new IllegalStateException("x"), rec("THIS", s));
        attrs("error.type", "java.lang.IllegalStateException", "db.response.status_code", null);
        assertEquals(3L, f.zabbix("db.client.errors[]"));
    }

    @Test
    public void commitAndRollback() {
        start();
        Object c = connect(URL);
        Map<String, Object> commit = rec("THIS", c);
        commit.put(".CTX", new com.jitlogic.zorka.core.spy.SpyContext(f.sdefs().get("JDBC_TX"), "x.C", "commit", "()V", 1));
        ok("JDBC_TX", commit);
        assertEquals("db", f.traceType());
        attrs("db.operation.name", "COMMIT", "db.system.name", "postgresql", "db.query.text", null);
        Map<String, Object> rollback = rec("THIS", c);
        rollback.put(".CTX", new com.jitlogic.zorka.core.spy.SpyContext(f.sdefs().get("JDBC_TX"), "x.C", "rollback", "()V", 1));
        ok("JDBC_TX", rollback);
        attrs("db.operation.name", "ROLLBACK");
        assertEquals(1L, f.zabbix("db.client.calls[postgresql,app,COMMIT]"));
        assertEquals(1L, f.zabbix("db.client.calls[postgresql,app,ROLLBACK]"));
    }

    // batches

    @Test
    public void preparedBatch() {
        start();
        Object s = prepare(connect(URL), "INSERT INTO t VALUES (?)");
        for (int i = 0; i < 10; i++) {
            ok("JDBC_ADD_BATCH", rec("THIS", s));
        }
        ok("JDBC_EXEC_BATCH", rec("THIS", s, "ROWS", new int[]{1, 1, -2, 3}));
        attrs("db.operation.name", "BATCH INSERT", "db.operation.batch.size", 10L,
            "db.query.text", "INSERT INTO t VALUES (?)", "db.response.affected_rows", 5L);

        ok("JDBC_ADD_BATCH", rec("THIS", s));
        ok("JDBC_EXEC_BATCH", rec("THIS", s, "ROWS", new long[]{7L}));
        attrs("db.operation.name", "INSERT", "db.operation.batch.size", null, "db.response.affected_rows", 7L);
        assertEquals(1L, f.zabbix("db.client.calls[postgresql,app,BATCH INSERT]"));
        assertEquals(1L, f.zabbix("db.client.calls[postgresql,app,INSERT]"));
    }

    @Test
    public void statementBatchIsResetByClearAndByAFailure() {
        start();
        Object s = statement(connect(URL));
        ok("JDBC_ADD_BATCH_SQL", rec("THIS", s, "SQL", "DELETE FROM a"));
        ok("JDBC_CLEAR_BATCH", rec("THIS", s));
        ok("JDBC_ADD_BATCH_SQL", rec("THIS", s, "SQL", "INSERT INTO a VALUES (1)"));
        ok("JDBC_ADD_BATCH_SQL", rec("THIS", s, "SQL", "UPDATE b SET x = 1"));
        failed("JDBC_EXEC_BATCH", new SQLException("x", "23505"), rec("THIS", s));
        attrs("db.operation.name", "BATCH", "db.operation.batch.size", 2L,
            "db.query.text", "INSERT INTO a VALUES (1); UPDATE b SET x = 1", "db.response.status_code", "23505");
        ok("JDBC_EXEC_BATCH", rec("THIS", s, "ROWS", new int[0]));
        attrs("db.operation.batch.size", null, "db.query.text", null, "db.operation.name", "other",
            "db.response.affected_rows", null);
    }

    // connections and statements

    @Test
    public void unmappedStatementGetsItsConnectionAndNeverItsText() {
        start();
        ok("JDBC_EXEC", rec("THIS", new Fake(connect(URL)), "ROWS", 1));
        attrs("db.system.name", "postgresql", "db.namespace", "app", "db.query.text", null, "db.operation.name", "other");
        ok("JDBC_EXEC_SQL", rec("THIS", new Fake(new Object()), "SQL", "SELECT 1"));
        attrs("db.system.name", "other_sql", "db.namespace", null, "server.address", null, "db.query.text", "SELECT 1");
        ok("JDBC_TX", rec("THIS", new Fake(null)));
        attrs("db.system.name", "other_sql");
    }

    /** A pool-like data source: knows its URL only after a while. */
    public static class Source {
        String url;

        public String getJdbcUrl() {
            return url;
        }
    }

    @Test
    public void dataSourceUrlIsUsedOnceItIsKnown() {
        start();
        Source ds = new Source();
        Object c1 = new Fake(null);
        ok("JDBC_DS_CONNECT", rec("THIS", ds, "RESULT", c1));
        ok("JDBC_TX", rec("THIS", c1));
        attrs("db.system.name", "other_sql");
        ds.url = URL;
        Object c2 = new Fake(null);
        ok("JDBC_DS_CONNECT", rec("THIS", ds, "RESULT", c2));
        ok("JDBC_TX", rec("THIS", c2));
        attrs("db.system.name", "postgresql", "db.namespace", "app");
        noSecrets();
    }

    @Test
    public void aMappedConnectionKeepsItsInfo() {
        start();
        Object c = connect(URL);
        Source ds = new Source();
        ds.url = "jdbc:mysql://other/x";
        ok("JDBC_DS_CONNECT", rec("THIS", ds, "RESULT", c));
        ok("JDBC_TX", rec("THIS", c));
        attrs("db.system.name", "postgresql");
    }

    @Test
    public void aDriverThatDeclinesTheUrlMapsNothing() {
        start();
        ok("JDBC_CONNECT", rec("THIS", new Object(), "URL", URL, "RESULT", null));
        assertEquals(0, f.module(JdbcModule.class).statements().connections());
    }

    // configuration

    @Test
    public void tracingOffStillRecordsTheMetric() {
        start(false);
        Object s = prepare(connect(URL), "SELECT 1");
        ok("JDBC_EXEC", rec("THIS", s));
        assertNull(f.traceType());
        assertTrue(f.traceAttrs().toString(), f.traceAttrs().isEmpty());
        failed("JDBC_EXEC", new SQLException("x", "1"), rec("THIS", s));
        assertTrue(f.traceAttrs().toString(), f.traceAttrs().isEmpty());
        assertEquals(2L, f.zabbix("db.client.calls[postgresql,app,SELECT]"));
        assertEquals(1L, f.zabbix("db.client.errors[postgresql]"));
    }

    @Test
    public void groupOffRegistersNoProbeAndNoMetric() {
        start("jdbc.instrument", "no", "jdbc.pool.instrument", "no", "sql.tags", "yes");
        assertTrue(f.sdefs().keySet().toString(), f.sdefs().isEmpty());
        assertNull(f.agent().getZabbixKeyRegistry().lookup("db.client.calls"));
        assertNull(f.agent().getZabbixKeyRegistry().lookup("zorka.tag.calls"));
    }

    @Test
    public void twelveProbes() {
        // the Probes of group jdbc; those of jdbc.pool are in JdbcPoolUnitTest
        start("jdbc.pool.instrument", "no");
        assertEquals(new TreeSet<String>(Arrays.asList("JDBC_EXEC_SQL", "JDBC_EXEC", "JDBC_EXEC_BATCH", "JDBC_ADD_BATCH",
            "JDBC_ADD_BATCH_SQL", "JDBC_CLEAR_BATCH", "JDBC_TX", "JDBC_PREPARE", "JDBC_CREATE_STMT", "JDBC_CONNECT",
            "JDBC_DS_CONNECT", "JDBC_SQLITE_SETUP")), new TreeSet<String>(f.sdefs().keySet()));
        for (SpyDefinition d : f.sdefs().values()) {
            assertNotNull(d.getName(), d.getMatcherSet());
        }
    }

    @Test
    public void tagsGoIntoTheTagMetric() {
        start("sql.tags", "yes", "sql.tags.1.sql", "^SELECT.*", "sql.tags.1", "READ");
        Object s = statement(connect(URL));
        ok("JDBC_EXEC_SQL", rec("THIS", s, "SQL", "SELECT * FROM t"));
        ok("JDBC_EXEC_SQL", rec("THIS", s, "SQL", "UPDATE t SET a = 1"));
        ok("JDBC_EXEC", rec("THIS", new Fake(null)));
        assertEquals(1L, f.zabbix("zorka.tag.calls[sql,READ]"));
        assertEquals(2L, f.zabbix("zorka.tag.calls[sql,OTHER]"));
        assertEquals(3L, f.zabbix("db.client.calls[]"));
    }

    @Test
    public void noTagMetricWithoutTags() {
        start();
        assertNull(f.agent().getZabbixKeyRegistry().lookup("zorka.tag.calls"));
    }

    @Test
    public void obsoleteKeysWarnOnceEach() {
        try (LogCapture log = LogCapture.start()) {
            start("sql.stats", "yes", "sql.stats.mbean", "x", "sql.trace", "yes", "sql.trace.time", "5",
                "sql.params", "yes", "sql.tags", "no", "sql.tags.0", "X");
            List<String> hits = new ArrayList<String>();
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("'sql.")) {
                    hits.add(l);
                }
            }
            assertEquals(hits.toString(), 4, hits.size());
            for (String k : Arrays.asList("sql.stats", "sql.stats.mbean", "sql.trace", "sql.trace.time")) {
                int n = 0;
                for (String l : hits) {
                    n += l.contains("'" + k + "' is obsolete") ? 1 : 0;
                }
                assertEquals(k, 1, n);
            }
        }
    }
}
