package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Commands of the sync driver: one {@code db} Span and one record of the metric around each. */
public class MongoSyncUnitTest extends MongoTestBase {

    private static final String[] VERSIONS = {"4.8", "5.13"};

    private void sync(String version, String... command) {
        assertEquals("ok", app.call(APP, "sync", version, "ok", command));
    }

    private void failing(String outcome, String exception) {
        try {
            app.call(APP, "sync", "5.13", outcome, new String[] {"find", "items"});
            fail("no exception");
        } catch (RuntimeException e) {
            assertEquals(exception, e.getClass().getName());
        }
    }

    @Test
    public void aFindIsOneSpanAndOneRecordInBothShapesOfTheDriver() {
        for (String version : VERSIONS) {
            restart(true);
            sync(version, "find", "items");

            TraceRecord span = onlySpan();
            assertEquals("db", f.symbols().symbolName(span.getMarker().getTraceId()));
            assertEquals("find", attr(span, "db.operation.name"));
            assertEquals("items", attr(span, "db.collection.name"));
            assertEquals("shop", attr(span, "db.namespace"));
            assertEquals("mongo-1", attr(span, "server.address"));
            assertEquals(27017, attr(span, "server.port"));
            assertEquals("CLIENT", attr(span, "span.kind"));
            assertNull(attr(span, "error.type"));
            assertNull(attr(span, "spring.data.operation"));
            assertFalse(isError(span));
            assertEquals(Collections.singletonMap("[mongodb, shop, find, items, mongo-1]", 1L), series());
        }
    }

    @Test
    public void anInsertAndAGetMoreNameTheirCollection() {
        sync("5.13", "insert", "items");
        assertEquals("insert", attr(onlySpan(), "db.operation.name"));
        assertEquals("items", attr(onlySpan(), "db.collection.name"));

        out.clear();
        sync("4.8", "getMore", "1", "collection", "items");
        assertEquals("getMore", attr(onlySpan(), "db.operation.name"));
        assertEquals("items", attr(onlySpan(), "db.collection.name"));
    }

    @Test
    public void anAggregateOfADatabaseHasNoCollection() {
        sync("5.13", "aggregate", "1");

        assertEquals("aggregate", attr(onlySpan(), "db.operation.name"));
        assertNull(attr(onlySpan(), "db.collection.name"));
        assertEquals(Collections.singletonMap("[mongodb, shop, aggregate, null, mongo-1]", 1L), series());
    }

    @Test
    public void aSkippedCommandGivesNoSpanAndNoRecord() {
        for (String name : new String[] {"hello", "isMaster", "ismaster", "saslStart", "saslContinue", "authenticate",
            "getnonce", "createUser", "updateUser", "copydbgetnonce", "copydbsaslstart", "copydb"}) {
            sync("5.13", name, "1");
        }

        assertEquals(0, spans().size());
        assertEquals(Collections.emptyMap(), series());

        sync("5.13", "find", "items");
        assertEquals("a skipped command leaves nothing behind", 1, spans().size());
    }

    @Test
    public void anErrorOfTheServerIsAFailedSpanWithItsCode() {
        failing("command error", COMMAND_EXCEPTION);

        TraceRecord span = onlySpan();
        assertTrue(isError(span));
        assertEquals(COMMAND_EXCEPTION, attr(span, "error.type"));
        assertEquals(2, attr(span, "db.response.status_code"));
        assertEquals(Collections.singletonMap("[mongodb, shop, find, items, mongo-1] " + COMMAND_EXCEPTION, 1L),
            series());
    }

    @Test
    public void anErrorOfTheDriverHasNoCode() {
        failing("timeout", "com.mongodb.MongoTimeoutException");

        assertEquals("com.mongodb.MongoTimeoutException", attr(onlySpan(), "error.type"));
        assertNull(attr(onlySpan(), "db.response.status_code"));
    }

    @Test
    public void noOtherValueOfACommandIsAnAttribute() {
        sync("5.13", "find", "items", "filter", "s3cret", "comment", "s3cret");
        sync("5.13", "custom", "s3cret");

        assertEquals(2, spans().size());
        for (TraceRecord span : spans()) {
            assertFalse(String.valueOf(span.getAttrs()), String.valueOf(span.getAttrs()).contains("s3cret"));
        }
        assertFalse(series().toString(), series().toString().contains("s3cret"));
    }

    @Test
    public void withoutTheTracerTheRecordStays() {
        restart(false);

        sync("5.13", "find", "items");
        failing("command error", COMMAND_EXCEPTION);

        assertEquals("{[mongodb, shop, find, items, mongo-1]=1, [mongodb, shop, find, items, mongo-1] "
            + COMMAND_EXCEPTION + "=1}", series().toString());
        assertEquals(0, spans().size());
    }

    @Test
    public void withTheGroupOffThereIsNoProbeAndNoSeries() {
        restart(true, "mongodb.instrument", "no");

        sync("5.13", "find", "items");

        assertFalse(String.valueOf(f.sdefs()), String.valueOf(f.sdefs()).contains("MONGO_"));
        assertEquals(0, spans().size());
        assertEquals(Collections.emptyMap(), series());
    }
}
