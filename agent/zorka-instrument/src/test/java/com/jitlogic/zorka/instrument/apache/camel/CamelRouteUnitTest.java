package com.jitlogic.zorka.instrument.apache.camel;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Route Spans of {@code apache/camel} through the instrumented fakes: one per exchange, until it is completed. */
public class CamelRouteUnitTest extends CamelTestBase {

    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String SPAN_ID = "b7ad6b7169203331";

    private static final String FAILURE = "com.example.camelapp.CamelScenarios$RouteFailure";

    @Test
    public void aRouteCompletedInsideItsFrameIsOneSpan() {
        start();
        long detached = AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN);

        send("work", "");

        TraceRecord r = only(routes());
        assertEquals("orders", attr(r, "integration.route"));
        assertEquals("camel-1", attr(r, "camel.context.name"));
        assertNull(attr(r, "integration.redelivery.count"));
        assertNull(attr(r, "error.type"));
        assertFalse(isError(r));
        assertTrue("Call Tree", r.numChildren() >= 1);
        assertEquals("not detached", detached, AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN));
        assertRecorded(1, 0);
    }

    @Test
    public void completionOnAnotherThreadAfterTheFrameEndsTheSpan() {
        start();
        long t0 = System.nanoTime();
        send("work,thread:50", "");
        long wall = System.nanoTime() - t0;

        assertEquals(1, emitted().size());
        TraceRecord r = only(routes());
        assertTrue("Call Tree", r.numChildren() >= 1);
        assertTrue("duration " + r.getDuration(), r.getDuration() >= 50000000L && r.getDuration() <= wall);
        assertRecorded(1, 0);
        assertTrue("time " + metric("time", "orders"), metric("time", "orders") >= 50);
    }

    @Test
    public void completionOnAnotherThreadBeforeTheFrameEndsIsNotLost() {
        start();
        long expired = AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED);

        send("work,join", "");

        assertEquals(1, emitted().size());
        assertEquals("orders", attr(only(routes()), "integration.route"));
        assertRecorded(1, 0);
        assertEquals(expired, AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED));
    }

    @Test
    public void completionRacingTheEndOfTheFrameIsRecordedOnce() {
        start();
        for (int i = 0; i < 300; i++) {
            send("thread:0", "");
        }
        assertEquals(300, routes().size());
        assertRecorded(300, 0);
    }

    @Test
    public void aUnitOfWorkOfTheCallerEndsTheSpan() {
        start();
        send("work", "caller");

        TraceRecord r = only(routes());
        assertTrue("duration " + r.getDuration(), r.getDuration() >= 30000000L);
        assertRecorded(1, 0);
    }

    @Test
    public void aSubRouteOfTheSameExchangeAddsNoRouteSpan() {
        start();
        send("sub", "");

        assertEquals("orders", attr(only(routes()), "integration.route"));
        assertRecorded(1, 0);
    }

    @Test
    public void aPlainPipelineIsNoRoute() {
        start();
        app.call(APP, "stepOnly", "pipeline", "");

        assertEquals(0, routes().size());
        assertEquals(0, metric("calls", ""));
    }

    @Test
    public void aNestedDoneOfOneUnitOfWorkCountsOnce() {
        start();
        send("work", "mdc");
        send("thread:5", "mdc");

        assertEquals(2, routes().size());
        assertRecorded(2, 0);
    }

    @Test
    public void redeliveriesAreCounted() {
        start();
        send("redelivered:2", "");
        assertEquals(2L, attr(only(routes()), "integration.redelivery.count"));

        forget();
        send("redelivered:3,thread:5", "");
        assertEquals(3L, attr(only(routes()), "integration.redelivery.count"));

        forget();
        send("redelivered:0", "");
        assertNull(attr(only(routes()), "integration.redelivery.count"));
        assertRecorded(3, 0);
    }

    @Test
    public void aFailedExchangeMarksItsRoute() {
        start();
        assertEquals(FAILURE, send("fail", ""));
        assertEquals(FAILURE, send("thread:5,fail", ""));

        assertEquals(2, routes().size());
        for (TraceRecord r : routes()) {
            assertTrue(isError(r));
            assertEquals(FAILURE, attr(r, "error.type"));
        }
        assertRecorded(2, 2);
    }

    private void assertContinued(String header, Object value) {
        forget();
        send("work", "", Collections.singletonMap(header, value));
        TraceRecord r = only(routes());
        assertEquals(header, TRACE_ID, ctx(r).getTraceIdHex());
        assertEquals(header, SPAN_ID, ctx(r).getParentIdHex());
        assertEquals("CONSUMER", String.valueOf(attr(r, "span.kind")).toUpperCase());
    }

    @Test
    public void theContextOfTheMessageIsContinued() {
        start();
        String w3c = "00-" + TRACE_ID + "-" + SPAN_ID + "-01";
        assertContinued("traceparent", w3c);
        assertContinued("traceparent", w3c.getBytes(StandardCharsets.UTF_8));
        assertContinued("b3", TRACE_ID + "-" + SPAN_ID + "-1");
        for (TraceRecord r : emitted()) {
            assertNull("no header becomes an attribute", attr(r, "b3"));
        }
        assertRecorded(3, 0);
    }

    @Test
    public void aHeaderThatIsNoTextIsIgnored() {
        start();
        Map<String, Object> h = new HashMap<String, Object>();
        h.put("traceparent", 17);
        send("work", "", h);

        assertNotEquals(TRACE_ID, ctx(only(routes())).getTraceIdHex());
    }

    @Test
    public void insideASpanTheRouteIsItsChildAndTheMessageContextIsIgnored() {
        start();
        send("work", "outer", Collections.<String, Object>singletonMap("traceparent",
            "00-" + TRACE_ID + "-" + SPAN_ID + "-01"));

        TraceRecord outer = only(spans("http", null));
        TraceRecord r = only(routes());
        assertEquals(ctx(outer).getTraceIdHex(), ctx(r).getTraceIdHex());
        assertEquals(ctx(outer).getSpanIdHex(), ctx(r).getParentIdHex());
        assertNotEquals(TRACE_ID, ctx(r).getTraceIdHex());
        assertRecorded(1, 0);
    }

    @Test
    public void whenTooManyExchangesAreInFlightTheSpanEndsWithTheFrame() {
        start();
        app.call(APP, "park", 10000);
        assertEquals(0, routes().size());

        send("redelivered:1,thread:60", "");
        TraceRecord r = only(routes());
        assertTrue("duration " + r.getDuration(), r.getDuration() < 60000000L);
        assertRecorded(1, 0);
    }

    @Test
    public void withoutTheTracerTheMetricIsStillTaken() {
        start("tracer", "no");
        send("work", "");
        send("thread:20", "");
        send("fail", "mdc");

        assertEquals(0, emitted().size());
        assertRecorded(3, 1);
        assertFalse(f.sdefs().containsKey("CAMEL_ENDPOINT"));
    }

    @Test
    public void aDisabledGroupDoesNothing() {
        start("camel.instrument", "no");
        assertNull(send("work,http", ""));

        for (String name : f.sdefs().keySet()) {
            assertFalse(name, name.startsWith("CAMEL_"));
        }
        assertEquals(0, emitted().size());
    }
}
