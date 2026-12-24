package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The Async Span of a statement on r2dbc-mariadb: its {@code Exchange}. */
public class R2dbcMariadbUnitTest extends R2dbcDriverTestBase {

    private static final String ALL = "SELECT * FROM item";
    private static final String ONE = "SELECT * FROM item WHERE id = ?";
    /** A statement without parameters has its SQL on the exchange, one with them on the message's parser. */
    private static final String[][] STATEMENTS = {{"sql:" + ALL}, {"sql:" + ONE, "bind:secret"}};

    private Object subscribed(String kind, String... sql) {
        restart(true);
        Object s = open(kind);
        steps(s, sql);
        steps(s, "execute", "subscribe");
        return s;
    }

    @Test
    public void aStatementIsOneSpanUntilItsResponseIsComplete() {
        for (String[] sql : STATEMENTS) {
            Object s = subscribed("mariadb", sql);
            io(s, "row");
            assertEquals(0, spans().size());
            io(s, "done");

            TraceRecord span = onlySpan("complete");
            assertEquals("mariadb", attr(span, "db.system.name"));
            assertEquals(sql[0].substring(4), attr(span, "db.query.text"));
            assertEquals("SELECT", attr(span, "db.operation.name"));
            assertEquals("shop", attr(span, "db.namespace"));
            assertEquals("maria-1", attr(span, "server.address"));
            assertEquals(3306, attr(span, "server.port"));
            assertNull(attr(span, "db.operation.batch.size"));
        }
    }

    @Test
    public void behindAFailoverClientThereIsNoAddress() {
        Object s = subscribed("mariadb-failover", "sql:" + ALL);
        io(s, "done");

        TraceRecord span = onlySpan("complete");
        assertEquals("shop", attr(span, "db.namespace"));
        assertNull(attr(span, "server.address"));
        assertNull(attr(span, "server.port"));
    }

    /** No driver code runs at the cancel: it is seen at the end of the drain. */
    @Test
    public void aCancelEndsTheSpanWhenTheResponseIsDrained() {
        for (String[] sql : STATEMENTS) {
            Object s = subscribed("mariadb", sql);
            io(s, "row", "cancel", "row");
            assertEquals(0, spans().size());
            io(s, "done");

            onlySpan("cancel");
        }
    }

    @Test
    public void anErrorOfTheServerHasItsSqlState() {
        for (String[] sql : STATEMENTS) {
            Object s = subscribed("mariadb", sql);
            io(s, "error:42000");

            serverError("42000");
        }
    }

    @Test
    public void aLostConnectionIsAnErrorWithItsException() {
        for (String[] sql : STATEMENTS) {
            Object s = subscribed("mariadb", sql);
            io(s, "lost");

            ioError(io.r2dbc.spi.R2dbcException.class);
        }
    }

    @Test
    public void whatTheDriverSendsForItselfHasNoSpan() {
        Object s = open("mariadb");
        steps(s, "internal", "done", "done", "done");
        steps(s, "sql:" + ALL, "execute", "subscribe", "done", "internal", "done", "done", "done");

        onlySpan("complete");
    }

    @Test
    public void anExchangeTheDriverMakesItselfTakesNothingLeftBehind() {
        for (String exchange : new String[] {"direct", "handshake"}) {
            Object s = open("mariadb-multi");
            steps(s, "batch:DELETE FROM a|DELETE FROM b", "execute", exchange, "done");

            assertEquals(exchange, 0, spans().size());
        }
    }

    @Test
    public void eachBindingIsASpan() {
        Object s = subscribed("mariadb", "sql:" + ONE, "bind:1", "add", "bind:2");
        steps(s, "done", "done");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertNull(attr(spans.get(1), "db.operation.batch.size"));
        assertEquals(2, calls());
    }

    @Test
    public void eachStatementOfABatchSentAloneIsASpanOfItsOwn() {
        Object s = subscribed("mariadb", "batch:DELETE FROM a|UPDATE b SET v = 1");
        steps(s, "done", "done");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals("DELETE FROM a", attr(spans.get(0), "db.query.text"));
        assertEquals("UPDATE b SET v = 1", attr(spans.get(1), "db.query.text"));
        assertEquals("UPDATE", attr(spans.get(1), "db.operation.name"));
        assertNull(attr(spans.get(1), "db.operation.batch.size"));
    }

    @Test
    public void aBatchJoinedIntoOneRequestIsOneSpan() {
        Object s = subscribed("mariadb-multi", "batch:DELETE FROM a|DELETE FROM b");
        steps(s, "done");

        TraceRecord span = onlySpan("complete");
        assertEquals("DELETE FROM a; DELETE FROM b", attr(span, "db.query.text"));
        assertEquals("BATCH DELETE", attr(span, "db.operation.name"));
        assertEquals(2, attr(span, "db.operation.batch.size"));
    }

    @Test
    public void aPreparationHasNoSpanOfItsOwn() {
        Object s = subscribed("mariadb-prepare", "sql:" + ONE, "bind:1");
        io(s, "done", "done");

        assertEquals(ONE, attr(onlySpan("complete"), "db.query.text"));
    }

    @Test
    public void aPreparationThatFailsIsTheStatementsSpan() {
        Object s = subscribed("mariadb-prepare", "sql:" + ONE, "bind:1");
        io(s, "error:42000");

        assertEquals(ONE, attr(serverError("42000"), "db.query.text"));
    }
}
