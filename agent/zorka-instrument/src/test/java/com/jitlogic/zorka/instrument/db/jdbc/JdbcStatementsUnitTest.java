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

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.ref.WeakReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class JdbcStatementsUnitTest {

    private static final String URL = "jdbc:postgresql://u:secret@db1:5432/app?password=secret";

    /** A statement as {@code Dyn} sees it. */
    public static class Stmt {
        private final Object connection;
        int calls;

        Stmt(Object connection) {
            this.connection = connection;
        }

        public Object getConnection() {
            calls++;
            return connection;
        }
    }

    private InstrumentFixture f;
    private JdbcStatements st;

    @Before
    public void start() {
        f = InstrumentFixture.builder().modules("tracer").start();
        st = new JdbcStatements(f.slots().get(0).context().dyn(), JdbcStatements.MAX_ENTRIES);
    }

    @After
    public void stop() {
        f.close();
    }

    @Test
    public void connectionInfoHasTheParsedUrlOnly() {
        ConnectionInfo c = ConnectionInfo.of(URL);
        assertEquals("postgresql", c.system());
        assertEquals("app", c.namespace());
        assertEquals("db1", c.address());
        assertEquals(Integer.valueOf(5432), c.port());
        ConnectionInfo unknown = ConnectionInfo.of(null);
        assertEquals("other_sql", unknown.system());
        assertNull(unknown.namespace());
        assertNull(unknown.address());
        assertNull(unknown.port());
    }

    @Test
    public void limitIsAHundredThousandEntries() {
        assertEquals(100000, JdbcStatements.MAX_ENTRIES);
    }

    @Test
    public void mappedStatementKeepsItsInfoUntilTheSqlChanges() {
        ConnectionInfo c = ConnectionInfo.of(URL);
        Object s = new Object();
        assertNull(st.get(s));
        st.mapStatement(s, c, "SELECT 1");
        StatementInfo first = st.get(s);
        assertEquals("SELECT", first.operation());
        assertEquals("SELECT 1", first.sql());
        assertSame(c, first.connection());
        st.mapStatement(s, c, "SELECT 1");
        assertSame(first, st.get(s));
        st.mapStatement(s, c, "DELETE FROM t");
        assertEquals("DELETE", st.get(s).operation());
    }

    @Test
    public void unmappedStatementIsResolvedThroughItsConnectionOnce() {
        Object conn = new Object();
        ConnectionInfo c = ConnectionInfo.of(URL);
        st.mapConnection(conn, c);
        Stmt s = new Stmt(conn);
        StatementInfo i = st.resolve(s);
        assertSame(c, i.connection());
        assertNull(i.sql());
        assertEquals("other", i.operation());
        assertSame(i, st.resolve(s));
        assertEquals(1, s.calls);
        assertEquals("other_sql", st.resolve(new Stmt(new Object())).connection().system());
        assertEquals("other_sql", st.resolve(new Stmt(null)).connection().system());
    }

    @Test
    public void unreachableStatementsAndConnectionsAreForgotten() throws Exception {
        Object conn = new Object();
        Object stmt = new Object();
        st.mapConnection(conn, ConnectionInfo.of(URL));
        st.mapStatement(stmt, st.connection(conn), "SELECT 1");
        WeakReference<Object> cr = new WeakReference<Object>(conn);
        WeakReference<Object> sr = new WeakReference<Object>(stmt);
        conn = null;
        stmt = null;
        Object liveConn = new Object();
        Object liveStmt = new Object();
        long deadline = System.nanoTime() + 5000000000L;
        while (System.nanoTime() < deadline
            && (cr.get() != null || sr.get() != null || st.connections() != 1 || st.statements() != 1)) {
            System.gc();
            Thread.sleep(10);
            st.mapConnection(liveConn, ConnectionInfo.of(URL));
            st.mapStatement(liveStmt, st.connection(liveConn), "SELECT 1");
        }
        assertNull(cr.get());
        assertNull(sr.get());
        assertEquals(1, st.connections());
        assertEquals(1, st.statements());
        assertNotNull(st.get(liveStmt));
    }

    @Test
    public void aFullTableFailsNoCall() {
        JdbcStatements small = new JdbcStatements(f.slots().get(0).context().dyn(), 1);
        Object a = new Object();
        Stmt b = new Stmt(null);
        small.mapStatement(a, ConnectionInfo.UNKNOWN, "SELECT 1");
        assertEquals("other_sql", small.resolve(b).connection().system());
        assertNull(small.get(b));
        assertNotNull(small.get(a));
    }

    // batches

    @Test
    public void batchOfAPreparedStatement() {
        StatementInfo i = new StatementInfo(ConnectionInfo.UNKNOWN, "INSERT INTO t VALUES (?)");
        i.addBatch(null);
        assertEquals("INSERT", i.batchOperation());
        i.addBatch(null);
        assertEquals(2, i.batchCount());
        assertEquals("BATCH INSERT", i.batchOperation());
        assertEquals("INSERT INTO t VALUES (?)", i.batchText());
        i.resetBatch();
        assertEquals(0, i.batchCount());
        assertEquals("INSERT", i.batchOperation());
    }

    @Test
    public void batchOfStatementTexts() {
        StatementInfo i = new StatementInfo(ConnectionInfo.UNKNOWN, null);
        assertEquals("other", i.batchOperation());
        assertNull(i.batchText());
        i.addBatch("INSERT INTO a VALUES (1)");
        assertEquals("INSERT", i.batchOperation());
        assertEquals("INSERT INTO a VALUES (1)", i.batchText());
        i.addBatch("INSERT INTO b VALUES (1)");
        i.addBatch("INSERT INTO a VALUES (1)");
        assertEquals("BATCH INSERT", i.batchOperation());
        assertEquals("INSERT INTO a VALUES (1); INSERT INTO b VALUES (1)", i.batchText());
        i.addBatch("DELETE FROM a");
        assertEquals("BATCH", i.batchOperation());
        i.addBatch("INSERT INTO a VALUES (2)");
        assertEquals("BATCH", i.batchOperation());
        i.resetBatch();
        i.addBatch("UPDATE a SET x = 1");
        assertEquals("UPDATE", i.batchOperation());
        assertEquals("UPDATE a SET x = 1", i.batchText());
    }

    @Test
    public void atMostSixteenBatchTextsAreKept() {
        StatementInfo i = new StatementInfo(ConnectionInfo.UNKNOWN, null);
        for (int n = 0; n < 20; n++) {
            i.addBatch("DELETE FROM t" + n);
        }
        assertEquals(20, i.batchCount());
        assertEquals("BATCH DELETE", i.batchOperation());
        assertEquals(16, i.batchText().split("; ").length);
    }

    @Test
    public void batchOfAnUnknownPreparedStatement() {
        StatementInfo i = new StatementInfo(ConnectionInfo.UNKNOWN, null);
        i.addBatch(null);
        i.addBatch(null);
        assertEquals("BATCH", i.batchOperation());
        assertNull(i.batchText());
    }
}
