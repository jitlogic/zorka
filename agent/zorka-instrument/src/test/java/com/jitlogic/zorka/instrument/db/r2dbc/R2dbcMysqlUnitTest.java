package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The Async Span of a statement on r2dbc-mysql: its exchangeable, ended by {@code dispose} and what follows it. */
public class R2dbcMysqlUnitTest extends R2dbcDriverTestBase {

    /** Statements with parameters, which every version family sends through an exchangeable. */
    private static final String[] KINDS = {"mysql-1.0", "mysql-1.0-prepare", "mysql-1.4", "mysql-1.4-prepare"};

    private static final String SELECT = "SELECT * FROM item WHERE id = ?id";
    private static final String ALL = "SELECT * FROM item";

    private Object subscribed(String kind, String... sql) {
        restart(true);
        Object s = open(kind);
        steps(s, sql);
        steps(s, "execute", "subscribe");
        return s;
    }

    private Object selecting(String kind) {
        return subscribed(kind, "sql:" + SELECT, "bind:secret");
    }

    @Test
    public void aStatementIsOneSpanUntilItsResponseIsComplete() {
        for (String kind : KINDS) {
            Object s = selecting(kind);
            io(s, "row");
            assertEquals(0, spans().size());
            io(s, "done");

            TraceRecord span = onlySpan("complete");
            assertEquals("mysql", attr(span, "db.system.name"));
            assertEquals("SELECT", attr(span, "db.operation.name"));
            assertEquals("CLIENT", attr(span, "span.kind"));
            // a prepared statement is sent with the plain markers
            assertEquals(kind.endsWith("prepare") ? "SELECT * FROM item WHERE id = ?" : SELECT,
                attr(span, "db.query.text"));
            assertNull(attr(span, "db.namespace"));
            assertNull(attr(span, "server.address"));
            assertNull(attr(span, "db.operation.batch.size"));
        }
    }

    @Test
    public void theSpanIsAChildOfTheRequest() {
        TraceRecord parent = request(() -> {
            Object s = open("mysql-1.4");
            steps(s, "sql:" + ALL, "execute", "subscribe", "done");
            return null;
        });

        SpanContexts.assertChild(parent, onlySpan("complete"));
    }

    @Test
    public void bindingsOfOneStatementAreOneSpan() {
        Object s = subscribed("mysql-1.4", "sql:" + SELECT, "bind:1", "add", "bind:2", "add");
        steps(s, "done");

        TraceRecord span = onlySpan("complete");
        assertEquals(2, attr(span, "db.operation.batch.size"));
        assertEquals("BATCH SELECT", attr(span, "db.operation.name"));
    }

    @Test
    public void aCancelEndsTheSpanWhileTheDriverDrains() {
        for (String kind : KINDS) {
            Object s = selecting(kind);
            io(s, "row", "cancel");
            onlySpan("cancel");
            io(s, "row", "done");
            onlySpan("cancel");
        }
    }

    @Test
    public void anErrorOfTheServerHasItsSqlState() {
        for (String kind : KINDS) {
            Object s = selecting(kind);
            io(s, "error:42000");

            serverError("42000");
        }
    }

    @Test
    public void aLostConnectionIsAnErrorWithItsException() {
        for (String kind : KINDS) {
            Object s = selecting(kind);
            io(s, "lost");

            ioError(io.r2dbc.spi.R2dbcException.class);
        }
    }

    @Test
    public void aStatementStillQueuedEndsWithItsCancel() {
        Object s = subscribed("mysql-1.4", "sql:" + ALL);
        steps(s, "sql:DELETE FROM item", "execute", "subscribe", "cancel");
        onlySpan("cancel");
        steps(s, "done");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals("complete", attr(spans.get(1), "zorka.db.async.outcome"));
    }

    @Test
    public void aStatementStillQueuedEndsAsErrorWithTheConnection() {
        Object s = subscribed("mysql-1.4", "sql:" + ALL);
        steps(s, "sql:DELETE FROM item", "execute", "subscribe", "lost");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        for (TraceRecord span : spans) {
            assertEquals("error", attr(span, "zorka.db.async.outcome"));
        }
        assertEquals("java.lang.IllegalStateException", attr(spans.get(0), "error.type"));
        assertEquals("DELETE FROM item", attr(spans.get(0), "db.query.text"));
        assertEquals("io.r2dbc.spi.R2dbcException", attr(spans.get(1), "error.type"));
        assertEquals(2, calls());
    }

    @Test
    public void whatTheDriverSendsForItselfHasNoSpan() {
        Object s = open("mysql-1.4");
        steps(s, "internal:SELECT @@version", "done", "commit", "done");
        steps(s, "sql:" + SELECT, "bind:1", "execute", "subscribe", "done", "commit", "done");
        onlySpan("complete");
        steps(s, "internal:SELECT @@version", "done");

        onlySpan("complete");
    }

    @Test
    public void statementsOfOneConnectionKeepTheirOwnSql() {
        Object s = open("mysql-1.4-prepare");
        steps(s, "sql:DELETE FROM a WHERE id = ?x", "bind:1", "execute");
        steps(s, "execute-other:DELETE FROM b");
        steps(s, "subscribe", "done");

        assertEquals("DELETE FROM a WHERE id = ?", attr(onlySpan("complete"), "db.query.text"));
    }

    @Test
    public void aBatchJoinedIntoOneRequestIsOneSpan() {
        Object s = subscribed("mysql-1.4", "batch:DELETE FROM a|DELETE FROM b");
        steps(s, "done");

        TraceRecord span = onlySpan("complete");
        assertEquals("DELETE FROM a; DELETE FROM b", attr(span, "db.query.text"));
        assertEquals("BATCH DELETE", attr(span, "db.operation.name"));
        assertEquals(2, attr(span, "db.operation.batch.size"));
    }

    @Test
    public void aBatchSentStatementByStatementIsOneSpan() {
        Object s = subscribed("mysql-1.0", "batch:DELETE FROM a|DELETE FROM b");
        steps(s, "done");

        TraceRecord span = onlySpan("complete");
        assertEquals("DELETE FROM a; DELETE FROM b", attr(span, "db.query.text"));
        assertEquals(2, attr(span, "db.operation.batch.size"));
    }

    /** 1.0.6 hands such a statement to a handler: there is no object to end. */
    @Test
    public void onOneZeroAStatementWithoutParametersHasNoSpan() {
        Object s = subscribed("mysql-1.0", "sql:" + ALL);
        steps(s, "row", "done");

        assertEquals(0, spans().size());
        assertEquals(0, calls());
    }
}
