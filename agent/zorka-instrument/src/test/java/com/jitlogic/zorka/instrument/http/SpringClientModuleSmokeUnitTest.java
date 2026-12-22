package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientResponse;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientResponse7;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.test.support.ContextHeaders;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ReadOnlyCarriers;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.BufferingClientHttpResponseWrapper;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.net.URI;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Chains of {@code http/spring-client} ({@code SPRING_WEB_HTTP_CLIENT}) on fake Spring objects. */
public class SpringClientModuleSmokeUnitTest {

    private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final String LINK = "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(boolean dtrace, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(dtrace)
            .modules("http/spring-client");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private static DTraceContext dtraceContext() {
        return new DTraceContext(42L, 24L, 44L, 64L, System.currentTimeMillis(), TracerLib.DFM_ZIPKIN);
    }

    private long calls(String key) {
        return ((Number) fixture.zabbix(key)).longValue();
    }


    private Map<String, Object> clientRec(FakeHttpHeaders out, FakeHttpHeaders in) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeClientRequest("http://shop/api", out, "POST"));
        rec.put("RESP", new FakeClientResponse(in, 201));
        rec.put("T", 2000000L);
        return rec;
    }

    @Test
    public void httpClientRecordsHeadersAndRequestAttributes() {
        start(false, "http.headers", "yes", "http.headers.include", "Accept,X-Multi,content-type");
        FakeHttpHeaders out = new FakeHttpHeaders().with("Accept", "text/html").with("X-Multi", "a", "b");
        FakeHttpHeaders in = new FakeHttpHeaders().with("Content-Type", "application/json");

        Map<String, Object> rec = fixture.run("SPRING_WEB_HTTP_CLIENT", clientRec(out, in),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertNotNull(rec);
        assertEquals(attrs.toString(), "http://shop/api", attrs.get("url.full"));
        assertEquals("shop", attrs.get("server.address"));
        assertEquals("the default port of the scheme", 80, ((Number) attrs.get("server.port")).intValue());
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals("201", attrs.get("http.response.status_code"));
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals("http", fixture.traceType());
        assertEquals("text/html", attrs.get("http.request.header.accept"));
        assertEquals("first value", "a", attrs.get("http.request.header.x-multi"));
        assertEquals("application/json", attrs.get("http.response.header.content-type"));
        assertEquals(1L, calls("http.client.calls[POST,shop,201]"));
        assertEquals(1L, calls("http.client.calls[]"));
    }

    @Test
    public void httpClientCopiesNoHeaderByDefault() {
        start(false);
        FakeHttpHeaders out = new FakeHttpHeaders().with("Accept", "text/html").with("Authorization", "Bearer S");
        fixture.run("SPRING_WEB_HTTP_CLIENT", clientRec(out, new FakeHttpHeaders().with("Set-Cookie", "s=1")),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        for (String k : fixture.traceAttrs().keySet()) {
            assertFalse(k, k.startsWith("http.request.header.") || k.startsWith("http.response.header."));
        }
    }

    @Test
    public void httpClientStatusOfASpring7ResponseComesFromGetStatusCode() {
        start(false);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeClientRequest("http://shop/api", new FakeHttpHeaders(), "GET"));
        rec.put("RESP", new FakeClientResponse7(new FakeHttpHeaders(), 204));
        rec.put("T", 2000000L);

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals(fixture.traceAttrs().toString(), "204", fixture.traceAttrs().get("http.response.status_code"));
    }

    @Test
    public void httpClientWithoutAHostStillCountsAndHasNoServerAttributes() {
        start(false);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeClientRequest("/relative", new FakeHttpHeaders(), "GET"));
        rec.put("RESP", new FakeClientResponse(new FakeHttpHeaders(), 200));
        rec.put("T", 2000000L);

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertFalse(fixture.traceAttrs().containsKey("server.address"));
        assertFalse(fixture.traceAttrs().containsKey("server.port"));
        assertEquals(1L, calls("http.client.calls[GET]"));
        assertEquals(1L, calls("http.client.calls[]"));
    }

    @Test
    public void httpClientWritesContextToEmptyHeaders() {
        start(true);
        FakeHttpHeaders out = new FakeHttpHeaders().with("Accept", "text/html");
        Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(e.getKey(), Collections.singletonList(e.getValue()), out.get(e.getKey()));
        }
        assertEquals("text/html", out.get("Accept").get(0));
        assertEquals(expected.size() + 1, out.size());
        assertEquals("CLIENT", fixture.traceAttrs().get("span.kind"));
    }

    /**
     * The call is made on a thread that resumed a handed-off Async Span (WebFlux server Span, then
     * {@code subscribeOn(boundedElastic)}): that Span's context has no propagation mode, and the request still gets
     * the headers of the call's own context, in the Async Span's trace.
     */
    @Test
    public void httpClientInAResumedAsyncSpanWritesContextToHeaders() {
        start(true);
        TracerLib tracer = fixture.agent().getTracerLib();
        LTraceHandler th = ((LTracer) fixture.agent().getTracer()).getLtHandler();
        Object key = new Object();
        tracer.asyncSpanBeginFrom("http", key, null, null);
        th.traceEnter(fixture.symbols().methodId(getClass().getName(), "worker", "()V"), System.nanoTime());
        tracer.resumeContext(key, "async");
        DTraceContext resumed;
        FakeHttpHeaders out = new FakeHttpHeaders().with("Accept", "text/html");
        Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
        try {
            resumed = th.currentSpanContext();
            fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);
        } finally {
            th.traceReturn(System.nanoTime());
        }

        DTraceContext own = (DTraceContext) rec.get("DTRACE");
        assertNotNull(own);
        assertEquals(resumed.getTraceIdHex(), own.getTraceIdHex());
        assertEquals(resumed.getSpanId(), own.getParentId());
        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(e.getKey(), Collections.singletonList(e.getValue()), out.get(e.getKey()));
        }
    }

    @Test
    public void httpClientKeepsAnExistingTraceparentAndLinksIt() {
        start(true);
        FakeHttpHeaders out = new FakeHttpHeaders().with("Traceparent", TRACEPARENT);
        Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        assertEquals(1, out.size());
        assertEquals(Collections.singletonList(TRACEPARENT), out.get("Traceparent"));
        assertEquals(LINK, fixture.traceAttrs().get("zorka.links"));
    }

    @Test
    public void httpClientSkipsReadOnlyHeadersWithOneDebugLineAndNoAgentError() {
        start(true, ReadOnlyCarriers.DEBUG_LOG, "DEBUG");
        final FakeHttpHeaders out = new FakeHttpHeaders().readOnly();

        ReadOnlyCarriers.assertSkipped(fixture, "SPRING_WEB_HTTP_CLIENT", () -> {
            Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
            rec.put("DTRACE", dtraceContext());
            return rec;
        }, out::writes);

        assertTrue(out.isEmpty());
    }

    @Test
    public void httpClientAddsNoHeadersWithoutDtraceContext() {
        start(false);
        FakeHttpHeaders out = new FakeHttpHeaders();
        Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
        rec.put("x-b3-traceid", "stray");

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        assertTrue(out.toString(), out.isEmpty());
    }

    @Test
    public void httpClientCanBeSwitchedOff() {
        start(false, "http.client.instrument", "no");
        assertFalse(fixture.sdefs().containsKey("SPRING_WEB_HTTP_CLIENT"));
    }

    @Test
    public void httpClientTraceFollowsHttpTrace() {
        start(false, "http.trace", "no");
        Map<String, Object> rec = clientRec(new FakeHttpHeaders().with("A", "1"), new FakeHttpHeaders());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        assertNull(fixture.traceAttrs().get("http.request.header.a"));
        assertNull(fixture.traceAttrs().get("url.full"));
    }

    @Test
    public void aBufferingWrapperIsUnwrappedForTheStatus() {
        start(false);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeClientRequest("http://shop/api", new FakeHttpHeaders(), "GET"));
        rec.put("RESP", new BufferingClientHttpResponseWrapper(new FakeClientResponse7(new FakeHttpHeaders(), 204)));

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals("204", fixture.traceAttrs().get("http.response.status_code"));
        assertEquals(1L, calls("http.client.calls[GET,shop,204]"));
    }

    @Test
    public void aSimpleResponseIsNeverAskedForItsStatusOrHeaders() {
        start(false, "http.headers", "yes", "http.headers.include", "content-type");
        SimpleClientHttpResponse.ASKED.set(0);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeClientRequest("http://shop/api", new FakeHttpHeaders(), "POST"));
        rec.put("RESP", new BufferingClientHttpResponseWrapper(new SimpleClientHttpResponse()));

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals(0, SimpleClientHttpResponse.ASKED.get());
        assertNull(fixture.traceAttrs().get("http.response.status_code"));
        assertEquals("counted without a status", 1L, calls("http.client.calls[POST,shop]"));
    }

    /** A request with Spring 7's {@code HttpHeaders} (no {@code Map}). */
    public static final class Request7 {
        private final HttpHeaders headers;

        Request7(HttpHeaders headers) {
            this.headers = headers;
        }

        public HttpHeaders getHeaders() {
            return headers;
        }

        public String getMethod() {
            return "GET";
        }

        public URI getURI() {
            return URI.create("http://shop/api");
        }
    }

    @Test
    public void spring7HeadersReceiveTheContextThroughSet() {
        start(true);
        HttpHeaders out = new HttpHeaders();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new Request7(out));
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(e.getKey(), Collections.singletonList(e.getValue()), out.values(e.getKey()));
        }
        assertEquals("CLIENT", fixture.traceAttrs().get("span.kind"));
    }

    @Test
    public void spring7HeadersKeepAPresetTraceparentAndLinkIt() {
        start(true);
        HttpHeaders out = new HttpHeaders();
        out.set("traceparent", TRACEPARENT);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new Request7(out));
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        assertEquals(Collections.singletonList(TRACEPARENT), out.values("traceparent"));
        assertEquals(1, out.size());
        assertEquals(LINK, fixture.traceAttrs().get("zorka.links"));
    }

    @Test
    public void spring7HeadersKeepAPresetTracestate() {
        start(true);
        for (String app : new String[]{null, "app=1"}) {
            HttpHeaders out = new HttpHeaders();
            if (app != null) {
                out.set("tracestate", app);
            }
            DTraceContext parent = new DTraceContext(42L, 24L, 44L, 64L, System.currentTimeMillis(), TracerLib.DFM_W3C);
            parent.setTraceState("up=1");
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("REQ", new Request7(out));
            rec.put("DTRACE", parent);

            fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

            assertEquals(Collections.singletonList(app != null ? app : "up=1"), out.values("tracestate"));
            assertEquals(1, out.values("traceparent").size());
        }
    }

    @Test
    public void obsoleteSpringClientKeysWarn() {
        try (com.jitlogic.zorka.instrument.test.support.LogCapture log =
                 com.jitlogic.zorka.instrument.test.support.LogCapture.start()) {
            start(false, "spring.http.client", "no");
            int n = 0;
            for (String l : log.lines(org.slf4j.impl.ZorkaLogLevel.WARN)) {
                if (l.contains("'spring.http.client'") && l.contains("http.client.instrument")) {
                    n++;
                }
            }
            assertEquals(1, n);
        }
        assertTrue("the obsolete key switches nothing off", fixture.sdefs().containsKey("SPRING_WEB_HTTP_CLIENT"));
    }
}
