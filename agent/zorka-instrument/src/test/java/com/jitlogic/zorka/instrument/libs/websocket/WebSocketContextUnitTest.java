package com.jitlogic.zorka.instrument.libs.websocket;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** The trace contexts of the message Spans of {@code libs/websocket}: each stays in the Trace of the Span around it. */
public class WebSocketContextUnitTest extends WebSocketTestBase {

    /** Makes a method of the scenarios an {@code http} Span, as that of a request. */
    private void traceRequests(String method, String... argTypes) {
        SpyLib spy = f.agent().getSpyLib();
        TracerLib tracer = f.agent().getTracerLib();
        spy.add(spy.instrument("REQUEST")
            .include(spy.byMethod(Spy.AC_PUBLIC, WebSocketFixture.APP, method, null, argTypes))
            .onEnter(tracer.begin("http", 0), tracer.injectContext(Tracer.DFK_CLIENT, null, null)));
    }

    private TraceRecord onlyRequest() {
        assertEquals(describe(out), 1, traces("http").size());
        return traces("http").get(0);
    }

    private void assertComponentChildOfRequest() {
        TraceRecord span = onlyWs();
        SpanContexts.assertChild(onlyRequest(), span);
        assertEquals("COMPONENT", attrs(span).get("span.kind"));
        assertEquals(Tracer.DFK_COMPONENT, span.getMarker().getDstate().getFlags() & TracerLib.DFK_MASK);
    }

    private void message() {
        messages("plain", "/ws/echo", "a");
    }

    private void frame() {
        call("frames", "/ws/echo", Arrays.asList("text"));
    }

    private void stompMessage() throws Exception {
        call("stomp", "/app/greet", "greet", "x");
    }

    private void traceMessages() {
        traceRequests("messages", "java.lang.String", "java.lang.String", "java.util.List");
    }

    /** {@code frames} and {@code stomp} are overloaded: only the one the other calls is the request. */
    private void traceFrames() {
        traceRequests("frames", "java.lang.String", "java.util.List", "boolean");
    }

    private void traceStomp() {
        traceRequests("stomp", "java.lang.String", "java.lang.String", "java.lang.Object", "boolean");
    }

    @Test
    public void aMessageSpanIsAComponentChildOfTheSpanAroundIt() {
        start("tracer.distributed", "yes");
        traceMessages();

        message();

        assertComponentChildOfRequest();
    }

    @Test
    public void aFrameSpanIsAComponentChildOfTheSpanAroundIt() {
        start("tracer.distributed", "yes");
        traceFrames();

        frame();

        assertComponentChildOfRequest();
    }

    @Test
    public void aStompSpanIsAComponentChildOfTheSpanAroundIt() throws Exception {
        start("tracer.distributed", "yes");
        traceStomp();

        stompMessage();

        assertComponentChildOfRequest();
    }

    @Test
    public void aMessageOutsideAnySpanIsARoot() {
        start("tracer.distributed", "yes");

        message();

        assertNotNull(onlyWs().getMarker().getDstate());
        assertEquals("a root without parent", 0L, onlyWs().getMarker().getDstate().getParentId());
    }

    @Test
    public void withDistributedTracingOffTheSpansHaveNoContextAndNoKind() throws Exception {
        start("tracer.distributed", "no");
        traceMessages();
        traceFrames();
        traceStomp();

        message();
        frame();
        stompMessage();

        assertEquals(describe(out), 3, ws().size());
        for (TraceRecord span : ws()) {
            assertNull(span.getMarker().getDstate());
            assertNull(attrs(span).get("span.kind"));
        }
    }
}
