package com.jitlogic.zorka.instrument.apache.camel;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Endpoint sends of {@code apache/camel} through the instrumented fakes: one sub-Span per send, scheme only. */
public class CamelEndpointUnitTest extends CamelTestBase {

    private static final String FAILURE = "com.example.camelapp.CamelScenarios$SendFailure";

    private void assertChildOf(TraceRecord parent, TraceRecord child) {
        assertEquals(ctx(parent).getTraceIdHex(), ctx(child).getTraceIdHex());
        assertEquals(ctx(parent).getSpanIdHex(), ctx(child).getParentIdHex());
    }

    @Test
    public void aSendIsAChildOfItsRouteAndShowsOnlyTheScheme() {
        start();
        send("http", "");

        TraceRecord s = only(sends());
        assertEquals("http", attr(s, "integration.endpoint"));
        assertEquals("com.example.camelapp.SyncProducer.process", attr(s, "code.function.name"));
        assertNull(attr(s, "integration.route"));
        assertFalse(isError(s));
        assertChildOf(only(routes()), s);
        for (TraceRecord r : emitted()) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                String v = String.valueOf(e.getValue());
                for (String secret : new String[]{"u:p", "h:1", "/x", "q=1"}) {
                    assertFalse(f.symbols().symbolName(e.getKey()) + "=" + v, v.contains(secret));
                }
            }
        }
    }

    @Test
    public void aUriWithoutAValidSchemeIsUnknown() {
        start();
        send("bad-uri", "");
        assertEquals("unknown", attr(only(sends()), "integration.endpoint"));
    }

    @Test
    public void aSyncCallThatDelegatesToTheAsyncOneIsOneSpan() {
        start();
        send("seda", "");
        assertEquals("seda", attr(only(sends()), "integration.endpoint"));
    }

    @Test
    public void aWrappingProducerIsOneSpan() {
        start();
        send("wrap", "");
        assertEquals("com.example.camelapp.WrappingProducer.process", attr(only(sends()), "code.function.name"));
    }

    @Test
    public void everySendOfARouteIsItsOwnSpan() {
        start();
        send("http,seda,http", "");
        assertEquals(3, sends().size());
        for (TraceRecord s : sends()) {
            assertChildOf(only(routes()), s);
        }
    }

    @Test
    public void aRouteBegunInsideASendStartsAfresh() {
        start();
        send("http", "template,outer");

        TraceRecord outer = only(spans("http", null));
        TraceRecord route = only(routes());
        List<TraceRecord> sends = sends();
        assertEquals(2, sends.size());
        TraceRecord inner = sends.get(0);
        TraceRecord direct = sends.get(1);
        assertEquals("http", attr(inner, "integration.endpoint"));
        assertEquals("direct", attr(direct, "integration.endpoint"));
        assertChildOf(outer, direct);
        assertChildOf(direct, route);
        assertChildOf(route, inner);
    }

    @Test
    public void aSendOnTheThreadThatContinuesTheRouteIsAChildOfTheRoute() {
        start();
        send("thread:50,http,seda", "");

        TraceRecord route = only(routes());
        assertEquals(2, sends().size());
        for (TraceRecord s : sends()) {
            assertChildOf(route, s);
            assertNotEquals(attr(route, "thread.id"), attr(s, "thread.id"));
            assertNotNull(attr(s, "thread.name"));
            assertNotEquals(attr(route, "thread.name"), attr(s, "thread.name"));
        }
    }

    @Test
    public void aSendOutsideAnyTraceIsNotTraced() {
        start();
        app.call(APP, "stepOnly", "http", "");
        assertEquals(0, emitted().size());

        app.call(APP, "stepOnly", "http", "outer");
        assertChildOf(only(spans("http", null)), only(sends()));
    }

    @Test
    public void aFailedSendIsAnError() {
        start();
        assertEquals(FAILURE, send("http-fail", ""));
        assertEquals(FAILURE, send("seda-fail", ""));
        assertEquals(FAILURE, send("thread:50,http-fail", ""));

        assertEquals(3, sends().size());
        for (TraceRecord s : sends()) {
            assertTrue(isError(s));
            assertEquals(FAILURE, attr(s, "error.type"));
        }
        assertRecorded(3, 3);
    }

    @Test
    public void aFailedSendLeavesNothingOnTheThread() {
        start();
        send("http-fail", "");
        forget();
        send("http", "");
        assertEquals(1, sends().size());
    }

    @Test
    public void withoutDistributedTracingSendsAreStillSpans() {
        start("tracer.distributed", "no");
        send("http", "");
        assertEquals("http", attr(only(sends()), "integration.endpoint"));
        assertEquals(1, routes().size());
    }
}
