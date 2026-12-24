package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static java.util.Arrays.asList;
import static org.junit.Assert.assertEquals;

/**
 * Module {@code jdbc} on a statement of sqlite-jdbc, which declares its calls with SQL in a class that implements no
 * {@code java.sql} interface: with no pool around it, the interface matchers alone see none of them.
 */
public class JdbcSqliteUnitTest extends JdbcDispatchBase {

    @Before
    public void startAgent() {
        start(JdbcModuleUnitTest.CATALOG);
        app = new TransformingLoader(f.agent(), "org.sqlite.");
    }

    @Test
    public void theStatementsThatSetAConnectionUpAreNotRecorded() {
        app.call("org.sqlite.SQLiteConfig", "run");

        List<Object> texts = new ArrayList<Object>();
        for (TraceRecord r : out) {
            texts.add(attr(r, "db.query.text"));
        }
        assertEquals(describe(), asList((Object) "SELECT 1", "SELECT 2"), texts);
        assertEquals(2, calls());
        assertNoSpyErrors();
    }

    @Test
    public void statementsWithoutAPoolAreRecorded() {
        app.call("org.sqlite.jdbc3.JDBC3Statement", "run");

        List<Object> spans = new ArrayList<Object>();
        for (TraceRecord r : out) {
            spans.add(attr(r, "db.operation.name") + ": " + attr(r, "db.query.text"));
        }
        assertEquals(describe(), asList((Object) "SELECT: SELECT 1", "SELECT: SELECT a FROM t",
            "UPDATE: UPDATE t SET a = 1", "BATCH INSERT: INSERT INTO t VALUES (1); INSERT INTO t VALUES (2)"), spans);
        assertEquals(4, calls());
        assertNoSpyErrors();
    }
}
