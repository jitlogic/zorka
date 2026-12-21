package com.jitlogic.zorka.instrument.libs.webclient;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The WebClient client Span: one Async Span per {@code exchange}, begun on the subscribing thread under its current
 * Span, with the client attributes; none inside an outer client request; re-sends counted, not new Spans.
 */
public class WebClientSpanUnitTest extends WebClientTestBase {

    @Test
    public void oneExchangeGivesOneClientSpanWithTheClientAttributes() {
        start();
        Map<String, Object> flow = webClient("GET", "http://user:secret@svc.local:8081/items/4?q=1#f", null);
        attempt(flow);
        respond(flow, 200);

        TraceRecord span = onlyClientSpan();
        Map<String, Object> a = attrs(span);
        assertEquals("http", name(span.getMarker().getTraceId()));
        assertEquals("GET", a.get("http.request.method"));
        assertEquals("http://svc.local:8081/items/4", a.get("url.full"));
        assertEquals("svc.local", a.get("server.address"));
        assertEquals(8081, a.get("server.port"));
        assertEquals("200", a.get("http.response.status_code"));
        assertEquals("1.1", a.get("network.protocol.version"));
        assertNull(a.get("error.type"));
        assertNull(a.get("http.request.resend_count"));
        assertEquals(1L, clientCalls("GET,svc.local,200"));
        assertEquals(1L, clientCalls(""));
        assertNotNull("the exchange went on", flow.get("ops"));
    }

    @Test
    public void theSpanIsAChildOfTheSubscribingThreadsSpan() {
        start();
        call("server", (Runnable) () -> {
            Map<String, Object> flow = webClient("POST", "http://svc/a", null);
            attempt(flow);
            respond(flow, 201);
        });

        List<TraceRecord> servers = spans("SERVER");
        assertEquals(describe(out), 1, servers.size());
        TraceRecord client = onlyClientSpan();
        assertEquals(ctx(servers.get(0)).getTraceIdHex(), ctx(client).getTraceIdHex());
        assertEquals(ctx(servers.get(0)).getSpanId(), ctx(client).getParentId());
        assertEquals("201", attrs(client).get("http.response.status_code"));
    }

    @Test
    public void insideAnOuterClientRequestTheExchangeOpensNoSpan() {
        start();
        Object status = call("outer", (Runnable) () -> {
            Map<String, Object> flow = webClient("GET", "http://svc/inner", null);
            Map<String, String> sent = attempt(flow);
            assertNull("no injection: the outer request carries the headers", sent.get("traceparent"));
            respond(flow, 200);
        });

        assertEquals(200, status);
        TraceRecord span = onlyClientSpan();
        assertEquals("http://outer/x", attrs(span).get("url.full"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void aSecondWriteOfTheRequestIsAResendNotASecondSpan() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        attempt(flow);
        attempt(flow);
        respond(flow, 200);

        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals(1, a.get("http.request.resend_count"));
        assertEquals("200", a.get("http.response.status_code"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void aFollowedRedirectIsAResendOfTheSameSpan() {
        start();
        final Map<String, Object> flow = webClient("GET", "http://svc/old", null);
        attempt(flow);
        onLoop(() -> call("respond", flow, 302, "HTTP/1.1", "http://svc/new"));
        attempt(flow);
        respond(flow, 200);

        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals(1, a.get("http.request.resend_count"));
        assertEquals("200", a.get("http.response.status_code"));
        assertNull(a.get("error.type"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void eachSubscriptionIsAnExchangeOfItsOwn() {
        start();
        for (int i = 0; i < 3; i++) {
            Map<String, Object> flow = webClient("GET", "http://svc/a", null);
            attempt(flow);
            respond(flow, 200);
        }

        assertEquals(3, clientSpans().size());
        assertEquals(3L, clientCalls(""));
    }

    @Test
    public void overAnotherConnectorTheExchangeOpensNoSpan() {
        start();
        Map<String, Object> ok = jdk(null);
        Map<String, Object> failed = jdk(new java.net.ConnectException("Connection refused"));

        assertEquals("the exchange went on", "response", ok.get("value"));
        assertNotNull("the error reached the subscriber", failed.get("error"));
        assertNull("no injection without a WebClient Span", ((Map<?, ?>) ok.get("sent")).get("traceparent"));
        assertEquals(describe(out), 0, clientSpans().size());
    }

    @Test
    public void overASubclassOfReactorsConnectorTheExchangeGetsTheSpan() {
        start();
        Map<String, Object> flow = webClientSubclass("GET", "http://svc/sub");
        Map<String, String> sent = attempt(flow);
        respond(flow, 200);

        TraceRecord span = onlyClientSpan();
        Map<String, Object> a = attrs(span);
        assertEquals("GET", a.get("http.request.method"));
        assertEquals("200", a.get("http.response.status_code"));
        assertEquals(1L, clientCalls(""));
        assertNotNull("the trace context goes into the subclass's request", sent.get("traceparent"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> webClientSubclass(String method, String url) {
        return (Map<String, Object>) call("webClientSubclass", method, url);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> jdk(Throwable error) {
        return (Map<String, Object>) call("webClientJdk", "GET", "http://svc/jdk", error);
    }
}
