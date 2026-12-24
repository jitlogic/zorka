package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** Spring Data MongoDB: the template method on its commands, and a Span per event of a change stream. */
public class MongoSpringUnitTest extends MongoTestBase {

    private static final String READING_TASK = "org.springframework.data.mongodb.core.messaging.CursorReadingTask";

    /** The {@code http} Span around the task of an event. */
    private TraceRecord request() {
        synchronized (out) {
            for (TraceRecord r : out) {
                if (r.getMarker() != null && "http".equals(f.symbols().symbolName(r.getMarker().getTraceId()))) {
                    return r;
                }
            }
        }
        throw new AssertionError("no http Span");
    }

    private Object operation(TraceRecord span) {
        return attr(span, "spring.data.operation");
    }

    private void assertNothingLeft() {
        out.clear();
        app.call(APP, "sync", "5.13", "ok", new String[] {"find", "items"});
        assertNull(operation(onlySpan()));
    }

    @Test
    public void theTemplateMethodNamesItsCommands() {
        app.call(APP, "template", "insert");
        assertEquals("insert", operation(onlySpan()));
        assertNothingLeft();

        out.clear();
        app.call(APP, "template", "find");
        assertEquals("find", operation(onlySpan()));
        assertNothingLeft();
    }

    @Test
    public void theOuterTemplateMethodNamesTheCommandsOfBoth() {
        app.call(APP, "template", "findOne");

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals("findOne", operation(spans.get(0)));
        assertEquals("findOne", operation(spans.get(1)));
        assertNothingLeft();
    }

    @Test
    public void aTemplateMethodThatThrowsLeavesNothing() {
        try {
            app.call(APP, "template", "failing find");
            fail("no exception");
        } catch (RuntimeException e) {
            assertEquals(COMMAND_EXCEPTION, e.getClass().getName());
        }
        assertEquals("find", operation(onlySpan()));
        assertNothingLeft();
    }

    @Test
    public void gettersAreNoOperations() {
        app.call(APP, "template", "getConverter");

        assertNull(operation(onlySpan()));
    }

    private void assertEvent(String operation) {
        TraceRecord event = spansOf("events").get(0);
        assertEquals("db", f.symbols().symbolName(event.getMarker().getTraceId()));
        assertEquals(operation, attr(event, "db.operation.name"));
        assertEquals("shop", attr(event, "db.namespace"));
        assertEquals("internal work, no client call", "COMPONENT", attr(event, "span.kind"));
        assertFalse(isError(event));
        assertFalse(String.valueOf(event.getAttrs()), String.valueOf(event.getAttrs()).contains("s3cret"));
    }

    @Test
    public void anEventOfAChangeStreamIsOneSpanAroundItsListener() {
        app.call(APP, "event", true, false);

        assertEquals(1, spansOf("events").size());
        assertEvent("changeStream");
        assertEquals("the listener's command", 1, spansOf("items").size());
        assertEquals("only the command is counted",
            Collections.singletonMap("[mongodb, shop, find, items, mongo-1]", 1L), series());
    }

    @Test
    public void theEventSpanIsAChildOfTheSpanAroundItAndTheListenersCommandItsChild() {
        traceRequests(READING_TASK, "run");

        app.call(APP, "event", true, false);

        TraceRecord event = spansOf("events").get(0);
        SpanContexts.assertChild(request(), event);
        SpanContexts.assertChild(event, spansOf("items").get(0));
    }

    @Test
    public void withDistributedTracingOffTheEventSpanHasNoContextAndNoKind() {
        restart(true, "tracer.distributed", "no");
        traceRequests(READING_TASK, "run");

        app.call(APP, "event", true, false);

        TraceRecord event = spansOf("events").get(0);
        assertNull(event.getMarker().getDstate());
        assertNull(attr(event, "span.kind"));
    }

    @Test
    public void anEventOfATailableCursorHasAnOperationOfItsOwn() {
        app.call(APP, "event", false, false);

        assertEvent("tailableCursor");
    }

    @Test
    public void aListenerThatThrowsGivesNoFailedSpan() {
        app.call(APP, "event", true, true);

        assertEquals(1, spans().size());
        assertEvent("changeStream");
    }
}
