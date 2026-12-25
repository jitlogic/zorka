package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The Async Span of a statement on oracle-r2dbc: from its JDBC statement's execution to that statement's close. */
public class R2dbcOracleUnitTest extends R2dbcDriverTestBase {

    private static final String ALL = "SELECT * FROM item";

    @Test
    public void aStatementIsOneSpanUntilItsJdbcStatementCloses() {
        for (String kind : new String[] {"oracle", "oracle-call"}) {
            Object s = subscribed(kind, "sql:" + ALL);
            assertEquals(0, spans().size());
            io(s, "done");

            TraceRecord span = onlySpan("complete");
            assertEquals("oracle.db", attr(span, "db.system.name"));
            assertEquals(ALL, attr(span, "db.query.text"));
            assertEquals("SELECT", attr(span, "db.operation.name"));
            assertNull(attr(span, "db.namespace"));
            assertNull(attr(span, "server.address"));
        }
    }

    /** oracle-r2dbc 1.0.0 never closes the statement of a cancelled row stream; 1.1+ closes it after the cancel. */
    @Test
    public void aCancelledRowStreamHasItsSpanOnlyWhenItsStatementCloses() {
        for (String kind : new String[] {"oracle", "oracle-call"}) {
            Object s = subscribed(kind, "sql:" + ALL);
            io(s, "row", "cancel");
            assertEquals(0, spans().size());
            assertEquals(0, calls());

            io(s, "done");
            onlySpan("complete");
        }
    }

    @Test
    public void anErrorHasTheSqlStateOfItsException() {
        for (String kind : new String[] {"oracle", "oracle-call"}) {
            Object s = subscribed(kind, "sql:" + ALL);
            io(s, "error:42000");

            serverError("42000");
        }
    }

    @Test
    public void anErrorOfAnotherStatementIsNotTaken() {
        Object s = subscribed("oracle", "sql:" + ALL);
        io(s, "stray", "done");

        onlySpan("complete");
    }

    /** Closed on the thread of the error, but with other SQL: the error is not kept for the next one either. */
    @Test
    public void anErrorNobodyTookIsForgottenAtTheNextClose() {
        Object s = subscribed("oracle", "sql:" + ALL);
        steps(s, "sql:SELECT other", "execute", "subscribe");
        io(s, "stray", "done", "done");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals("complete", attr(spans.get(1), "zorka.db.async.outcome"));
    }

    @Test
    public void anErrorOfABatchOfBindingsHasItsSqlState() {
        Object s = subscribed("oracle", "sql:INSERT INTO a VALUES (?)", "bind:1", "add", "bind:2");
        io(s, "error:23000");

        assertEquals(2, attr(serverError("23000"), "db.operation.batch.size"));
    }

    @Test
    public void whatTheDriverSendsForItselfHasNoSpan() {
        Object s = open("oracle");
        steps(s, "internal", "done", "done");
        steps(s, "sql:" + ALL, "execute", "subscribe", "done");

        onlySpan("complete");
    }

    @Test
    public void bindingsOfOneStatementAreOneSpan() {
        Object s = subscribed("oracle", "sql:INSERT INTO a VALUES (?)", "bind:1", "add", "bind:2");
        steps(s, "done");

        TraceRecord span = onlySpan("complete");
        assertEquals("BATCH INSERT", attr(span, "db.operation.name"));
        assertEquals(2, attr(span, "db.operation.batch.size"));
    }

    @Test
    public void eachStatementOfABatchIsASpanOfItsOwn() {
        Object s = subscribed("oracle", "batch:DELETE FROM a|UPDATE b SET v = 1");
        steps(s, "done", "done");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals("DELETE FROM a", attr(spans.get(0), "db.query.text"));
        assertEquals("UPDATE b SET v = 1", attr(spans.get(1), "db.query.text"));
        assertNull(attr(spans.get(1), "db.operation.batch.size"));
        assertEquals(2, calls());
    }
}
