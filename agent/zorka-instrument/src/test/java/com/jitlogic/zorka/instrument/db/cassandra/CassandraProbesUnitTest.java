package com.jitlogic.zorka.instrument.db.cassandra;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** One Span and one metric record per CQL request, whenever and however often the driver ends it. */
public class CassandraProbesUnitTest extends CassandraTestBase {

    private static final String SELECT_SERIES = "[cassandra, session_ks, SELECT, null, cass-1]";

    private void assertOneSuccess() {
        assertFalse(isError(onlySpan()));
        assertNull(attr(onlySpan(), "error.type"));
        assertEquals(Collections.singletonMap(SELECT_SERIES, 1L), series());
    }

    private void assertOneInvalidQuery() {
        assertTrue(isError(onlySpan()));
        assertEquals(INVALID_QUERY, attr(onlySpan(), "error.type"));
        assertEquals(Collections.singletonMap(SELECT_SERIES + " " + INVALID_QUERY, 1L), series());
    }

    @Test
    public void aSimpleRequestIsOneSpanAndOneRecord() {
        request("simple", false, "result");

        TraceRecord span = onlySpan();
        assertEquals("db", f.symbols().symbolName(span.getMarker().getTraceId()));
        assertEquals("SELECT v FROM items WHERE id = ?", attr(span, "db.query.text"));
        assertEquals("SELECT", attr(span, "db.operation.name"));
        assertEquals("session_ks", attr(span, "db.namespace"));
        assertNull(attr(span, "db.collection.name"));
        assertEquals("cass-1", attr(span, "server.address"));
        assertEquals(9042, attr(span, "server.port"));
        assertEquals("local_quorum", attr(span, "cassandra.consistency.level"));
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertOneSuccess();
    }

    @Test
    public void aBoundRequestLabelsItsTable() {
        request("bound", false, "result");

        TraceRecord span = onlySpan();
        assertEquals("INSERT INTO items (id, v) VALUES (?, ?)", attr(span, "db.query.text"));
        assertEquals("items", attr(span, "db.collection.name"));
        assertEquals("e2e", attr(span, "db.namespace"));
        assertEquals(Collections.singletonMap("[cassandra, e2e, INSERT, items, cass-1]", 1L), series());
    }

    @Test
    public void aBatchIsOneSpanWithItsSize() {
        request("batch", false, "result");

        TraceRecord span = onlySpan();
        assertEquals("BATCH INSERT", attr(span, "db.operation.name"));
        assertEquals(2, attr(span, "db.operation.batch.size"));
        assertNull(attr(span, "db.query.text"));
    }

    @Test
    public void aRequestAnsweredInsideTheConstructorIsOneSpan() {
        request("simple", true, "result");

        assertOneSuccess();
    }

    @Test
    public void aRequestThatFindsNoNodeInsideTheConstructorIsOneFailedSpanWithoutServer() {
        request("simple", true, "error-no-node");

        TraceRecord span = onlySpan();
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertNull(attr(span, "server.address"));
        assertNull(attr(span, "server.port"));
        assertEquals(Collections.singletonMap(
            "[cassandra, session_ks, SELECT, null, null] java.lang.IllegalStateException", 1L), series());
    }

    @Test
    public void anErrorOfTheNodeMarksTheSpan() {
        request("simple", false, "error");

        assertEquals("cass-1", attr(onlySpan(), "server.address"));
        assertOneInvalidQuery();
    }

    @Test
    public void aSecondEndCountsNothing() {
        request("simple", false, "result", "result");
        assertOneSuccess();
    }

    @Test
    public void anErrorAfterTheResultCountsNothing() {
        request("simple", false, "result", "error");
        assertOneSuccess();
    }

    @Test
    public void aResultOrASecondErrorAfterTheErrorCountsNothing() {
        request("simple", false, "error", "result", "error");
        assertOneInvalidQuery();
    }

    @Test
    public void anEndPointWithoutAddressGivesNoServer() {
        request("simple", false, "result-sni");

        assertNull(attr(onlySpan(), "server.address"));
        assertEquals(Collections.singletonMap("[cassandra, session_ks, SELECT, null, null]", 1L), series());
    }

    @Test
    public void noValueIsReadByDefault() {
        assertEquals(0, request("bound", false, "result"));

        assertNull(attr(onlySpan(), "db.query.parameter.0"));
        assertNull(attr(onlySpan(), "db.query.parameter.1"));
    }

    @Test
    public void sqlParamsPutsTheValuesOnTheSpanOnly() {
        restart(true, "sql.params", "yes");

        assertEquals(2, request("bound", false, "result"));

        assertEquals("7", attr(onlySpan(), "db.query.parameter.0"));
        assertEquals("secret", attr(onlySpan(), "db.query.parameter.1"));
        assertEquals(Collections.singletonMap("[cassandra, e2e, INSERT, items, cass-1]", 1L), series());
    }

    @Test
    public void withoutTheTracerNoProbeIsRegistered() {
        restart(false);

        request("simple", false, "result");

        assertFalse(String.valueOf(f.sdefs()), String.valueOf(f.sdefs()).contains("CASSANDRA_"));
        assertEquals(Collections.emptyMap(), series());
    }

    @Test
    public void withTheGroupOffNoProbeIsRegisteredAndNoSeriesExists() {
        restart(true, "cassandra.instrument", "no");

        request("simple", false, "result");

        assertFalse(String.valueOf(f.sdefs()), String.valueOf(f.sdefs()).contains("CASSANDRA_"));
        assertEquals(0, spans().size());
        assertEquals(Collections.emptyMap(), series());
    }
}
