package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The Async Span of a statement on r2dbc-mssql: the subscriber of its flow's {@code FluxDiscardOnCancel}. */
public class R2dbcMssqlUnitTest extends R2dbcDriverTestBase {

    private static final String ALL = "SELECT * FROM item";
    private static final String ONE = "SELECT * FROM item WHERE id = @id";

    /** One case for each of the four flows: kind and statement. */
    private static final String[][] FLOWS = {{"mssql", "sql:" + ALL}, {"mssql-1.0.7", "sql:" + ALL},
        {"mssql-cursor", "sql:" + ALL}, {"mssql", "sql:" + ONE, "bind:secret"},
        {"mssql-prepared", "sql:" + ONE, "bind:secret"}};

    private Object subscribed(String kind, String... sql) {
        restart(true);
        Object s = open(kind);
        steps(s, sql);
        steps(s, "execute", "subscribe");
        return s;
    }

    private Object subscribed(String[] flow) {
        return subscribed(flow[0], java.util.Arrays.copyOfRange(flow, 1, flow.length));
    }

    @Test
    public void aStatementIsOneSpanUntilItsFlowCompletes() {
        for (String[] flow : FLOWS) {
            Object s = subscribed(flow);
            io(s, "row");
            assertEquals(0, spans().size());
            io(s, "done");

            TraceRecord span = onlySpan("complete");
            assertEquals("microsoft.sql_server", attr(span, "db.system.name"));
            assertEquals(flow[1].substring(4), attr(span, "db.query.text"));
            assertEquals("SELECT", attr(span, "db.operation.name"));
            assertEquals("shop", attr(span, "db.namespace"));
            assertEquals("mssql-1", attr(span, "server.address"));
            assertEquals(1433, attr(span, "server.port"));
            assertNull(attr(span, "db.operation.batch.size"));
        }
    }

    @Test
    public void aCancelEndsTheSpanWhileTheDriverDrains() {
        for (String[] flow : FLOWS) {
            Object s = subscribed(flow);
            io(s, "row", "cancel");
            onlySpan("cancel");
            io(s, "row", "done");
            onlySpan("cancel");
        }
    }

    /** A cursor's flow cancels its own source when its result is complete. */
    @Test
    public void theCancelOfACompleteCursorIsNone() {
        Object s = subscribed("mssql-cursor", "sql:" + ALL);
        io(s, "row", "cursor-complete");
        assertEquals(0, spans().size());
        io(s, "done");

        onlySpan("complete");
    }

    @Test
    public void anErrorOfTheServerHasItsNumber() {
        for (String[] flow : FLOWS) {
            Object s = subscribed(flow);
            io(s, "error:208", "done");

            serverError("208");
        }
    }

    @Test
    public void anErrorTheDriverRecoversFromIsNone() {
        Object s = subscribed("mssql-prepared", "sql:" + ONE, "bind:1");
        io(s, "error:8179", "row", "done");

        onlySpan("complete");
    }

    @Test
    public void aLostConnectionIsAnErrorWithItsException() {
        for (String[] flow : FLOWS) {
            Object s = subscribed(flow);
            io(s, "lost");

            ioError(io.r2dbc.spi.R2dbcException.class);
        }
    }

    @Test
    public void whatTheDriverSendsForItselfHasNoSpan() {
        Object s = open("mssql");
        steps(s, "internal", "done");
        steps(s, "sql:" + ALL, "execute", "subscribe", "done", "internal", "done");

        onlySpan("complete");
    }

    @Test
    public void aBatchIsOneSpan() {
        Object s = subscribed("mssql", "batch:DELETE FROM a|DELETE FROM b");
        steps(s, "done");

        TraceRecord span = onlySpan("complete");
        assertEquals("DELETE FROM a; DELETE FROM b", attr(span, "db.query.text"));
        assertEquals("BATCH DELETE", attr(span, "db.operation.name"));
        assertEquals(2, attr(span, "db.operation.batch.size"));
    }

    @Test
    public void eachBindingIsASpan() {
        Object s = subscribed("mssql", "sql:" + ONE, "bind:1", "add", "bind:2");
        steps(s, "done", "done");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertNull(attr(spans.get(1), "db.operation.batch.size"));
        assertEquals(2, calls());
    }

    @Test
    public void whatTheDriverAppendsIsOnTheSpan() {
        Object s = subscribed("mssql", "sql:INSERT INTO a VALUES (1)", "generated:id");
        steps(s, "done");

        assertEquals("INSERT INTO a VALUES (1) SELECT SCOPE_IDENTITY() AS GeneratedKeys",
            attr(onlySpan("complete"), "db.query.text"));
    }
}
