package com.jitlogic.zorka.instrument.libs.webclient;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Reactor Netty's {@code HttpClient} used directly: one client Span per subscription, keyed by its
 * {@code HttpClientHandler}, injected per attempt at the exit of {@code requestWithBody}; none under WebClient (Spring's
 * {@code send} function) and only a claim under an outer client request.
 */
public class WebClientReactorNettyUnitTest extends WebClientTestBase {

    @Test
    public void directUseGivesOneSpanWithAttributesAndInjection() {
        start();
        Map<String, Object> flow = direct("PUT", "http://svc.local:9090/items/7?x=1", null);
        Map<String, String> sent = attempt(flow);
        respond(flow, 204);

        TraceRecord span = onlyClientSpan();
        Map<String, Object> a = attrs(span);
        assertEquals("PUT", a.get("http.request.method"));
        assertEquals("http://svc.local:9090/items/7", a.get("url.full"));
        assertEquals("svc.local", a.get("server.address"));
        assertEquals(9090, a.get("server.port"));
        assertEquals("204", a.get("http.response.status_code"));
        assertEquals("1.1", a.get("network.protocol.version"));
        String tp = sent.get("traceparent");
        assertNotNull(sent.toString(), tp);
        assertEquals(ctx(span).getSpanIdHex(), tp.split("-")[2]);
        assertEquals(1L, clientCalls("PUT,svc.local,204"));
    }

    @Test
    public void aRequestWithoutSendFunctionStillHasItsSpan() {
        start();
        @SuppressWarnings("unchecked")
        Map<String, Object> flow = (Map<String, Object>) call("direct", "GET", "http://svc/a", false, null);
        Map<String, String> sent = attempt(flow);
        respond(flow, 200);

        assertEquals("200", attrs(onlyClientSpan()).get("http.response.status_code"));
        assertNotNull(sent.get("traceparent"));
    }

    @Test
    public void anApplicationTraceparentSetInTheSendFunctionIsKeptAndLinked() {
        start();
        Map<String, Object> flow = direct("GET", "http://svc/a", APP_TP);
        Map<String, String> sent = attempt(flow);
        respond(flow, 200);

        assertEquals(APP_TP, sent.get("traceparent"));
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331",
            attrs(onlyClientSpan()).get("zorka.links"));
    }

    @Test
    public void aFollowedRedirectIsOneSpanWithOneResend() {
        start();
        final Map<String, Object> flow = direct("GET", "http://svc/old", null);
        attempt(flow);
        onLoop(() -> call("respond", flow, 301, "HTTP/1.1", "http://svc/new"));
        assertEquals("no end at the redirect", 0, clientSpans().size());
        Map<String, String> sent = attempt(flow);
        respond(flow, 200);

        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals(1, a.get("http.request.resend_count"));
        assertEquals("200", a.get("http.response.status_code"));
        assertNull(a.get("error.type"));
        assertNotNull(sent.get("traceparent"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void underWebClientReactorNettyOpensNoSecondSpan() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        attempt(flow);
        respond(flow, 200);

        assertEquals(1, clientSpans().size());
        assertEquals(1L, clientCalls(""));
        assertFalse(f.module(com.jitlogic.zorka.instrument.http.HttpModule.class)
            .clientClaimed(call("handler", flow)));
    }

    @Test
    public void underAnOuterClientRequestTheHandlerIsClaimedAndReportsItsResends() {
        start();
        call("outer", (Runnable) () -> {
            final Map<String, Object> flow = direct("GET", "http://svc/old", null);
            assertTrue(f.module(com.jitlogic.zorka.instrument.http.HttpModule.class)
                .clientClaimed(call("handler", flow)));
            attempt(flow);
            onLoop(() -> call("respond", flow, 302, "HTTP/1.1", "http://svc/new"));
            attempt(flow);
            respond(flow, 200);
        });

        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals("http://outer/x", a.get("url.full"));
        assertEquals(1, a.get("http.request.resend_count"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void aFinalErrorOfTheRetryFilterEndsTheSpan() {
        start();
        Map<String, Object> refused = direct("GET", "http://svc:1/a", null);
        fail(refused, new ConnectException("Connection refused"));
        Map<String, Object> broken = direct("GET", "http://svc/b", null);
        attempt(broken);
        fail(broken, new IOException("Connection reset"));
        assertEquals("a reset is retried once: only the refused request ended", 1, clientSpans().size());
        attempt(broken);
        fail(broken, new IOException("Connection reset"));

        assertEquals(2, clientSpans().size());
        for (TraceRecord r : clientSpans()) {
            Map<String, Object> a = attrs(r);
            if ("http://svc:1/a".equals(a.get("url.full"))) {
                assertEquals("java.net.ConnectException", a.get("error.type"));
            } else {
                assertEquals("java.io.IOException", a.get("error.type"));
                assertEquals(1, a.get("http.request.resend_count"));
            }
        }
        assertEquals(2L, clientCalls(""));
    }

    @Test
    public void aCancelEndsTheDirectSpan() {
        start();
        Map<String, Object> flow = direct("GET", "http://svc/a", null);
        attempt(flow);
        cancel(flow, "cancel");

        assertEquals("java.util.concurrent.CancellationException", attrs(onlyClientSpan()).get("error.type"));
    }
}
