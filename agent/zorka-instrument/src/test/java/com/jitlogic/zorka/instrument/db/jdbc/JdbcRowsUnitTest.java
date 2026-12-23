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
import com.jitlogic.zorka.instrument.BuiltinModules;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The fetch Spans and the rows counter of the Optional Probe Group {@code jdbc.rows}. */
public class JdbcRowsUnitTest extends JdbcDispatchBase {

    private static final String SQL = "SELECT a FROM t WHERE b = ?";
    private static final String ROWS = "db.response.returned_rows";
    private static final int ALL = Integer.MAX_VALUE;

    private Object source;
    private Object connection;

    private void startRows(String kind, int rows, String... props) {
        String[] all = new String[props.length + 2];
        all[0] = "jdbc.rows.instrument";
        all[1] = "yes";
        System.arraycopy(props, 0, all, 2, props.length);
        start(BuiltinModules.catalog(), all);
        connect(kind, rows);
    }

    private void connect(String kind, int rows) {
        source = source(kind, URL);
        connection = scenario("connection", source);
        rows("rows", source, connection, rows);
    }

    private Object rows(String method, Object... args) {
        return app.call(PACKAGE + "RowsScenarios", method, args);
    }

    private Object prepare() {
        return app.call(PACKAGE + "ParamsScenarios", "prepare", new Object[]{connection, SQL});
    }

    /** @return the rows of each fetch Span recorded */
    private List<Object> fetched() {
        List<Object> ret = new ArrayList<Object>();
        for (TraceRecord r : fetchSpans()) {
            ret.add(((Number) attr(r, ROWS)).longValue());
        }
        return ret;
    }

    private List<TraceRecord> fetchSpans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                collect(r, ret);
            }
        }
        return ret;
    }

    private void collect(TraceRecord r, List<TraceRecord> into) {
        if (attr(r, ROWS) != null) {
            into.add(r);
        }
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                collect(c, into);
            }
        }
    }

    /** @return the rows counter of the database; 0 while the agent has no such series */
    private long counted() {
        try {
            return ((Number) f.zabbix("db.client.returned_rows.count[postgresql,app]")).longValue();
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("unknown key"));
            return 0;
        }
    }

    private static List<Object> longs(long... values) {
        List<Object> ret = new ArrayList<Object>();
        for (long v : values) {
            ret.add(v);
        }
        return ret;
    }

    @Test
    public void allRowsAreCountedOnce() {
        startRows("pool", 1234);
        Object statement = prepare();
        Object rs = rows("query", statement, null);
        assertEquals(1234, rows("read", rs, ALL));
        assertEquals(describe(), longs(1234), fetched());
        assertEquals(1234L, counted());

        rows("close", rs);
        rows("close", statement);
        assertEquals(describe(), longs(1234), fetched());
        assertEquals(1234L, counted());

        TraceRecord span = fetchSpans().get(0);
        assertEquals("postgresql", attr(span, "db.system.name"));
        assertEquals("app", attr(span, "db.namespace"));
        assertEquals("db1", attr(span, "server.address"));
        assertEquals(SQL, attr(span, "db.query.text"));
        assertTrue(describe(), !describe().contains("secret"));
        assertNoSpyErrors();
    }

    @Test
    public void closeEndsAResultSetThatWasNotExhausted() {
        startRows("pool", 1234);
        Object rs = rows("query", prepare(), null);
        assertEquals(10, rows("read", rs, 10));
        assertEquals(describe(), longs(), fetched());
        rows("close", rs);
        rows("close", rs);
        assertEquals(describe(), longs(10), fetched());
        assertEquals(10L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void executeThenGetResultSetIsCounted() {
        startRows("pool", 3);
        rows("read", rows("executeThenGet", prepare(), null), ALL);
        rows("read", rows("executeThenGet", rows("statement", connection), "SELECT 2"), ALL);
        assertEquals(describe(), longs(3, 3), fetched());
        assertEquals(SQL, attr(fetchSpans().get(0), "db.query.text"));
        assertEquals("SELECT 2", attr(fetchSpans().get(1), "db.query.text"));
        assertEquals(6L, counted());
        assertNoSpyErrors();
    }

    /** The fake driver calls its own {@code getResultSet()} inside {@code executeQuery}. */
    @Test
    public void aDriverThatReadsItsOwnResultSetBehindAPoolGivesOneSpan() {
        startRows("pool", 5);
        Object statement = rows("statement", connection);
        for (int i = 0; i < 2; i++) {
            Object rs = rows("query", statement, "SELECT " + i);
            rows("read", rs, ALL);
            rows("close", rs);
        }
        rows("close", statement);
        assertEquals(describe(), longs(5, 5), fetched());
        assertEquals(10L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void aReusedStatementWithoutAPoolShowsTheTextOfItsLastExecution() {
        startRows("driver", 2);
        Object statement = rows("statement", connection);
        for (int i = 0; i < 2; i++) {
            rows("read", rows("query", statement, "SELECT " + i), ALL);
        }
        assertEquals(describe(), longs(2, 2), fetched());
        assertEquals("SELECT 0", attr(fetchSpans().get(0), "db.query.text"));
        assertEquals("SELECT 1", attr(fetchSpans().get(1), "db.query.text"));
        assertEquals(4L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void aResultSetNoExecutionReturnedIsNotCounted() {
        startRows("driver", 2);
        Object rs = rows("unasked", connection, 7);
        assertEquals(7, rows("read", rs, ALL));
        rows("close", rs);
        assertEquals(describe(), longs(), fetched());
        assertEquals(0L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void anEmptyResultSetCountsZero() {
        startRows("pool", 0);
        rows("read", rows("query", prepare(), null), ALL);
        assertEquals(describe(), longs(0), fetched());
        assertEquals(0L, counted());
    }

    @Test
    public void withoutTracingRowsAreStillCounted() {
        startRows("pool", 4, "tracer", "no");
        rows("read", rows("query", prepare(), null), ALL);
        assertEquals(4L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void withTheGroupOffNothingIsCounted() {
        start(BuiltinModules.catalog());
        connect("pool", 4);
        rows("read", rows("query", prepare(), null), ALL);
        assertEquals(describe(), longs(), fetched());
        assertEquals(0L, counted());
    }

    @Test
    public void withGroupJdbcOffNothingIsCounted() {
        startRows("pool", 4, "jdbc.instrument", "no");
        rows("read", rows("query", prepare(), null), ALL);
        assertEquals(describe(), longs(), fetched());
        assertEquals(0L, counted());
    }
}
