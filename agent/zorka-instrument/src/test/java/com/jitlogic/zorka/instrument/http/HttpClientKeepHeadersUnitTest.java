package com.jitlogic.zorka.instrument.http;

import org.junit.After;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * A client request never overwrites a trace header the application set on it, whichever way the context reaches the
 * carrier: at a wire call inside an outer request without headers, at a keyed begin inside one, per attempt of a
 * deferred wire client, or through the tracer's own injection (an outer request with a carrier, a keyed request).
 */
public class HttpClientKeepHeadersUnitTest {

    private static final String URL = "http://svc/a";
    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String APP_B3 = "80f198ee56343ba864fe8b2a57d3eff7-e457b5a2e4d86bd1-1";

    /** One way of sending a request whose headers are {@code carrier}. */
    private interface Send {
        void send(Map<String, String> carrier);
    }

    private KeyedClientFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
            f = null;
        }
    }

    @Test
    public void aWireCallInsideAnOuterRequestWithoutHeadersKeepsTheAppsHeaders() {
        keepsAppHeaders(carrier -> outerWithoutHeaders(
            () -> f.call("HTTP_EXT_WIRE", "com.example.http.WireClient", "send",
                new Object[]{null, carrier, URL}, () -> 200)));
    }

    @Test
    public void aKeyedBeginInsideAnOuterRequestWithoutHeadersKeepsTheAppsHeaders() {
        keepsAppHeaders(carrier -> outerWithoutHeaders(() -> f.begin(new Object(), URL, carrier)));
    }

    @Test
    public void everyAttemptOfADeferredWireClientKeepsTheAppsHeaders() {
        keepsAppHeaders(carrier -> {
            Map<String, String> retry = new HashMap<String, String>(carrier);
            Object exchange = new Object();
            f.deferred(new HashMap<String, String>(), URL, () -> {
                f.begin(exchange, URL, null);
                f.inject(exchange, carrier);
                f.inject(exchange, retry);
                return 200;
            });
            assertEquals("every attempt the same headers", carrier, retry);
        });
    }

    @Test
    public void anOuterRequestWithACarrierKeepsTheAppsHeaders() {
        keepsAppHeaders(carrier -> f.outer(carrier, URL, () -> 200));
    }

    @Test
    public void aKeyedRequestKeepsTheAppsHeaders() {
        keepsAppHeaders(carrier -> {
            Object key = new Object();
            f.begin(key, URL, carrier);
            f.end(key, 200, null);
        });
    }

    private void outerWithoutHeaders(Runnable body) {
        f.call("HTTP_EXT_OUTER_NOHDR", "com.example.http.OuterClient", "executeNoHeaders",
            new Object[]{null, URL}, () -> {
                body.run();
                return 200;
            });
    }

    /** Sends one request with {@code appHeaders} inside a server request that received {@code upstream}. */
    private Map<String, String> send(Send way, Map<String, String> upstream, Map<String, String> appHeaders) {
        Map<String, String> carrier = new HashMap<String, String>(appHeaders);
        f.server(upstream, () -> way.send(carrier));
        return carrier;
    }

    private void keepsAppHeaders(Send way) {
        f = new KeyedClientFixture(true);
        Map<String, String> w3c = KeyedClientFixture.UPSTREAM;

        Map<String, String> sent = send(way, w3c, Collections.<String, String>emptyMap());
        assertEquals("control: the upstream trace state is propagated", "up=1", sent.get("tracestate"));

        sent = send(way, w3c, Collections.singletonMap("tracestate", "app=1"));
        assertEquals("app=1", sent.get("tracestate"));
        assertTraceparent(sent);

        sent = send(way, w3c, Collections.singletonMap("baggage", "k=v"));
        assertEquals("k=v", sent.get("baggage"));
        assertTraceparent(sent);

        sent = send(way, w3c, Collections.singletonMap("b3", APP_B3));
        assertEquals(Collections.singletonMap("b3", APP_B3), sent);
        f.close();

        f = new KeyedClientFixture(true, "tracer.propagation", "zipkin");
        Map<String, String> zipkin = new LinkedHashMap<String, String>();
        zipkin.put("x-b3-traceid", TRACE_ID);
        zipkin.put("x-b3-spanid", "b7ad6b7169203331");
        zipkin.put("x-b3-sampled", "1");

        sent = send(way, zipkin, Collections.<String, String>emptyMap());
        assertEquals("control: the upstream sampling decision is propagated", "1", sent.get("x-b3-sampled"));

        sent = send(way, zipkin, Collections.singletonMap("x-b3-sampled", "0"));
        assertEquals("0", sent.get("x-b3-sampled"));
        assertEquals(TRACE_ID, sent.get("x-b3-traceid"));
    }

    private static void assertTraceparent(Map<String, String> sent) {
        String tp = sent.get("traceparent");
        assertNotNull(sent.toString(), tp);
        assertTrue(tp, tp.startsWith("00-" + TRACE_ID + "-"));
    }
}
