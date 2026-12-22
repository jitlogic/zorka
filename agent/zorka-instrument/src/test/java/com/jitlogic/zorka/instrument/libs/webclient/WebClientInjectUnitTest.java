package com.jitlogic.zorka.instrument.libs.webclient;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Header injection of the WebClient Span: at the exit of {@code writeTo}, into Spring's request headers, which go out
 * with the request; an application's {@code traceparent} is sent unchanged and becomes a link.
 */
public class WebClientInjectUnitTest extends WebClientTestBase {

    @Test
    public void aRequestWithoutTraceHeadersSendsTheSpansContext() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        Map<String, String> sent = attempt(flow);
        respond(flow, 200);

        TraceRecord span = onlyClientSpan();
        String tp = sent.get("traceparent");
        assertNotNull(sent.toString(), tp);
        String[] parts = tp.split("-");
        assertEquals(ctx(span).getTraceIdHex(), parts[1]);
        assertEquals(ctx(span).getSpanIdHex(), parts[2]);
        assertEquals("Reactor Netty's own headers stay", "ReactorNetty", sent.get("user-agent"));
    }

    @Test
    public void everyAttemptSendsTheSameContext() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        Map<String, String> first = attempt(flow);
        Map<String, String> second = attempt(flow);
        respond(flow, 200);

        assertNotNull(first.get("traceparent"));
        assertEquals(first.get("traceparent"), second.get("traceparent"));
    }

    @Test
    public void anApplicationTraceparentIsSentUnchangedAndLinked() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc/a", Collections.singletonMap("traceparent", APP_TP));
        Map<String, String> sent = attempt(flow);
        respond(flow, 200);

        assertEquals(APP_TP, sent.get("traceparent"));
        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", a.get("zorka.links"));
        assertEquals("CLIENT", a.get("span.kind"));
    }

    @Test
    public void anApplicationSamplingHeaderIsSentUnchanged() {
        start("tracer.propagation", "zipkin");
        for (String app : new String[]{null, "0"}) {
            Map<String, Object> flow = webClient("GET", "http://svc/a",
                app == null ? null : Collections.singletonMap("x-b3-sampled", app));
            Map<String, String> sent = attempt(flow);
            respond(flow, 200);

            assertEquals(sent.toString(), app != null ? app : "1", sent.get("x-b3-sampled"));
            assertNotNull(sent.toString(), sent.get("x-b3-traceid"));
        }
    }
}
