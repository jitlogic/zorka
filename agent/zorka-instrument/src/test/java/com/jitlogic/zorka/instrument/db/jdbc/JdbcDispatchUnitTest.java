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

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.sql.SQLException;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Module {@code jdbc} on an instrumented driver and pools: one Span and one call per call of the application. */
public class JdbcDispatchUnitTest extends JdbcDispatchBase {

    /** Kind of call, SQL, operation, affected rows. */
    private static final Object[][] KINDS = {
        {"execute(String)", "SELECT a FROM t", "SELECT", null},
        {"executeQuery(String)", "SELECT a FROM t", "SELECT", null},
        {"executeUpdate(String)", "UPDATE t SET a = 1", "UPDATE", 3L},
        {"executeQuery()", "SELECT a FROM t WHERE b = ?", "SELECT", null},
        {"executeUpdate()", "UPDATE t SET a = ?", "UPDATE", 3L},
        {"executeLargeUpdate()", "DELETE FROM t WHERE a = ?", "DELETE", 5000000003L},
        {"call", "{call p(?)}", "CALL", null},
        {"batch", "INSERT INTO t VALUES (?)", "BATCH INSERT", 30L},
        {"commit", null, "COMMIT", null},
        {"rollback", null, "ROLLBACK", null},
    };

    @Before
    public void startAgent() {
        start(JdbcModuleUnitTest.CATALOG);
    }

    private void fiftyCallsOfEachKind(String sourceKind, String url, String system, String ns, String host, Long port) {
        Object source = source(sourceKind, url);
        long before = 0;
        for (Object[] k : KINDS) {
            out.clear();
            String what = sourceKind + " " + k[0];
            List<Object> results = run(source, (String) k[0], (String) k[1], 50);

            assertEquals(what + "\n" + describe(), 50, out.size());
            assertEquals(what, before + 50, calls());
            before += 50;
            for (TraceRecord r : out) {
                assertEquals(what, "db", f.symbols().symbolName(r.getMarker().getTraceId()));
                assertEquals(what, system, attr(r, "db.system.name"));
                assertEquals(what, ns, attr(r, "db.namespace"));
                assertEquals(what, host, attr(r, "server.address"));
                Object p = attr(r, "server.port");
                assertEquals(what, port, p != null ? ((Number) p).longValue() : null);
                assertEquals(what, k[1], attr(r, "db.query.text"));
                assertEquals(what, k[2], attr(r, "db.operation.name"));
                Object rows = attr(r, "db.response.affected_rows");
                assertEquals(what, k[3], rows != null ? ((Number) rows).longValue() : null);
                Object size = attr(r, "db.operation.batch.size");
                assertEquals(what, "batch".equals(k[0]) ? 10L : null, size != null ? ((Number) size).longValue() : null);
            }
            for (Object result : results) {
                if (result instanceof Number) {
                    assertEquals(what, k[3], ((Number) result).longValue());
                }
            }
            String spans = describe();
            assertFalse(spans, spans.contains("secret") || spans.contains("u:") || spans.contains("password"));
        }
        assertEquals(before, ((Number) f.zabbix("db.client.calls[" + system + "," + ns + "]")).longValue());
        String discovery = String.valueOf(f.zabbix("db.client.discovery"));
        assertFalse(discovery, discovery.contains("secret") || discovery.contains("password"));
        assertNoSpyErrors();
    }

    @Test
    public void callsThroughAPool() {
        fiftyCallsOfEachKind("pool", URL, "postgresql", "app", "db1", 5432L);
    }

    @Test
    public void callsThroughADelegatingDataSourceOverDriverConnect() {
        fiftyCallsOfEachKind("delegating", URL, "postgresql", "app", "db1", 5432L);
    }

    @Test
    public void callsOnTheDriverAlone() {
        fiftyCallsOfEachKind("driver", "jdbc:h2:mem:shop;USER=u;PASSWORD=secret", "h2database", "shop", null, null);
    }

    @Test
    public void aPoolWithoutUrlHasTheDataFromItsFirstStatementOn() {
        Object c = scenario("connection", source("opaque", URL));
        scenario("call", c, "commit", null);
        assertEquals("other_sql", attr("db.system.name"));
        out.clear();
        scenario("call", c, "executeQuery()", "SELECT 1");
        assertEquals("postgresql", attr("db.system.name"));
        assertEquals("SELECT 1", attr("db.query.text"));
        out.clear();
        scenario("call", c, "commit", null);
        assertEquals("app", attr("db.namespace"));
        assertNoSpyErrors();
    }

    @Test
    public void everyFormOfCreateStatementAndAddBatchIsProbed() {
        Object source = source("pool", URL);
        run(source, "execute(String)", "SELECT 1", 1);         // createStatement()
        run(source, "executeQuery(String)", "SELECT 1", 1);    // createStatement(int, int)
        run(source, "batch", "INSERT INTO t VALUES (?)", 1);   // addBatch()
        out.clear();
        run(source, "batch(String)", "INSERT INTO a VALUES (1);INSERT INTO b VALUES (1)", 1);
        assertEquals("BATCH INSERT", attr("db.operation.name"));
        assertEquals(2L, attr("db.operation.batch.size"));
        assertEquals("INSERT INTO a VALUES (1); INSERT INTO b VALUES (1)", attr("db.query.text"));
        assertEquals(2L, attr("db.response.affected_rows"));
        for (String line : log.lines(org.slf4j.impl.ZorkaLogLevel.ERROR)) {
            assertFalse(line, line.contains("beyond method argument list"));
        }
    }

    @Test
    public void batchReturnsWhatTheDriverDid() {
        int[] counts = (int[]) run(source("pool", URL), "batch", "INSERT INTO t VALUES (?)", 1).get(0);
        assertArrayEquals(new int[]{3, 3, 3, 3, 3, 3, 3, 3, 3, 3}, counts);
    }

    @Test
    public void driverMethodsAndSavepointsAreNoExecutions() {
        Object source = source("driver", URL);
        scenario("executeWithFlags", scenario("connection", source));
        run(source, "rollback(Savepoint)", null, 3);
        run(source("pool", URL), "rollback(Savepoint)", null, 3);
        assertEquals(describe(), 0, out.size());
        assertEquals(0L, calls());
    }

    @Test
    public void theCallerGetsTheDriversException() {
        for (String kind : new String[]{"execute(String)", "executeUpdate()", "batch", "commit"}) {
            out.clear();
            Object source = source("pool", URL);
            SQLException failure = new SQLException("x", "23505");
            scenario("fail", source, failure);
            try {
                run(source, kind, "UPDATE t SET a = 1", 1);
                fail(kind);
            } catch (IllegalStateException e) {
                assertSame(kind, failure, e.getCause());
            }
            assertEquals(kind, "java.sql.SQLException", attr("error.type"));
            assertEquals(kind, "23505", attr("db.response.status_code"));
        }
        assertEquals(4L, ((Number) f.zabbix("db.client.errors[postgresql]")).longValue());
        assertNoSpyErrors();
    }

    @Test
    public void statementsAndConnectionsAreHeldWeakly() throws Exception {
        JdbcStatements st = f.module(JdbcModule.class).statements();
        run(source("pool", URL), "executeUpdate()", "UPDATE t SET a = ?", 50);
        assertTrue("statements " + st.statements(), st.statements() >= 50);
        long deadline = System.nanoTime() + 5000000000L;
        while (st.statements() > 10 || st.connections() > 10) {
            if (System.nanoTime() > deadline) {
                fail("maps still hold statements " + st.statements() + " and connections " + st.connections()
                    + " after 5 s, limit 10 each");
            }
            System.gc();
            Thread.sleep(10);
            run(source("pool", URL), "executeUpdate()", "UPDATE t SET a = ?", 1);
        }
        assertNull(st.get(new Object()));
    }
}
