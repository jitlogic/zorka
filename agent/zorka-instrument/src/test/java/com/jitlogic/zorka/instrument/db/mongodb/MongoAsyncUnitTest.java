package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Commands of the reactive driver: one Async Span and one record of the metric each. */
public class MongoAsyncUnitTest extends MongoTestBase {

    private static final String SERIES = "[mongodb, shop, find, items, mongo-1]";

    private void find(String version, boolean listening, String... ends) {
        app.call(APP, "async", version, listening, ends, new String[] {"find", "items"});
    }

    private void assertOneSuccess() {
        assertFalse(isError(onlySpan()));
        assertNull(attr(onlySpan(), "error.type"));
        assertEquals(Collections.singletonMap(SERIES, 1L), series());
    }

    @Test
    public void aCommandIsOneSpanAndOneRecordWithEitherSenderInBothShapes() {
        for (String version : new String[] {"4.8", "5.13"}) {
            for (boolean listening : new boolean[] {false, true}) {
                restart(true);
                find(version, listening, "succeeded");

                TraceRecord span = onlySpan();
                assertEquals("db", f.symbols().symbolName(span.getMarker().getTraceId()));
                assertEquals("find", attr(span, "db.operation.name"));
                assertEquals("items", attr(span, "db.collection.name"));
                assertEquals("shop", attr(span, "db.namespace"));
                assertEquals("mongo-1", attr(span, "server.address"));
                assertEquals(27017, attr(span, "server.port"));
                assertEquals("CLIENT", attr(span, "span.kind"));
                assertOneSuccess();
            }
        }
    }

    @Test
    public void aOneWayCommandEndsToo() {
        for (boolean listening : new boolean[] {false, true}) {
            restart(true);
            find("5.13", listening, "one-way");
            assertOneSuccess();
        }
    }

    @Test
    public void aFailedCommandIsAFailedSpanWithItsCode() {
        for (boolean listening : new boolean[] {false, true}) {
            restart(true);
            find("5.13", listening, "command error");

            assertTrue(isError(onlySpan()));
            assertEquals(COMMAND_EXCEPTION, attr(onlySpan(), "error.type"));
            assertEquals(2, attr(onlySpan(), "db.response.status_code"));
            assertEquals(Collections.singletonMap(SERIES + " " + COMMAND_EXCEPTION, 1L), series());
        }
    }

    @Test
    public void aSecondEndCountsNothing() {
        find("5.13", true, "succeeded", "succeeded", "command error", "one-way");
        assertOneSuccess();
    }

    @Test
    public void aSkippedCommandGivesNoSpanAndNoRecord() {
        app.call(APP, "async", "5.13", false, new String[] {"succeeded"}, new String[] {"hello", "1"});
        app.call(APP, "async", "5.13", true, new String[] {"command error"}, new String[] {"saslStart", "1"});

        assertEquals(0, spans().size());
        assertEquals(Collections.emptyMap(), series());
    }

    @Test
    public void aSenderMadeOutsideAnAsyncCommandStartsNothing() {
        app.call(APP, "receive");

        assertEquals(0, spans().size());
        assertEquals(Collections.emptyMap(), series());
    }

    @Test
    public void aSyncCommandStartsNoAsyncSpan() {
        app.call(APP, "sync", "5.13", "ok", new String[] {"find", "items"});

        assertOneSuccess();
    }

    @Test
    public void nestedCommandsKeepTheirOwnSpans() {
        for (boolean before : new boolean[] {true, false}) {
            restart(true);
            app.call(APP, "nested", before);

            assertEquals(2, spans().size());
            assertEquals(1, spansOf("outer").size());
            assertEquals(1, spansOf("inner").size());
        }
    }

    @Test
    public void aCommandThatFailsBeforeItsSenderExistsLeavesNothingBehind() {
        for (boolean callbackThrows : new boolean[] {false, true}) {
            restart(true);
            app.call(APP, "failingToEncode", callbackThrows);

            assertEquals(0, spans().size());
            assertEquals(Collections.emptyMap(), series());
        }
    }

    @Test
    public void aSyncCommandFromTheCallbackOfAnUnsentCommandIsTheOnlyOneRecorded() {
        for (String[] command : new String[][] {{"find", "items"}, {"hello", "1"}}) {
            restart(true);
            app.call(APP, "failingToEncodeThenSync", (Object) command);

            if ("find".equals(command[0])) {
                assertOneSuccess();
                assertEquals("find", attr(onlySpan(), "db.operation.name"));
            } else {
                assertEquals(0, spans().size());
                assertEquals(Collections.emptyMap(), series());
            }
        }
    }

    @Test
    public void withoutTheTracerNoAsyncProbeIsRegistered() {
        restart(false);

        find("5.13", false, "succeeded");

        assertEquals(Collections.emptyMap(), series());
        assertFalse(f.sdefs().containsKey("MONGO_CMD_ASYNC"));
        assertTrue(f.sdefs().containsKey("MONGO_CMD"));
    }
}
