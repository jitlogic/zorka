package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.apache.fake.FakeHc3Method;
import com.jitlogic.zorka.instrument.apache.fake.FakeHc4Host;
import com.jitlogic.zorka.instrument.apache.fake.FakeHc4Request;
import com.jitlogic.zorka.instrument.apache.fake.FakeHc4Response;
import com.jitlogic.zorka.instrument.apache.fake.FakeHcHeader;
import com.jitlogic.zorka.instrument.test.support.ContextHeaders;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ReadOnlyCarriers;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Chains of {@code apache/httpclient} on fake httpclient 3.x and 4.x objects, tracer and distributed tracing on. */
public class HttpClientModuleSmokeUnitTest {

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
            .modules("apache/httpclient");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private static DTraceContext dtraceContext() {
        return new DTraceContext(42L, 24L, 44L, 64L, System.currentTimeMillis(), TracerLib.DFM_ZIPKIN);
    }

    private static boolean has(FakeHcHeader[] headers, String name, String value) {
        for (FakeHcHeader h : headers) {
            if (name.equals(h.getName()) && value.equals(h.getValue())) {
                return true;
            }
        }
        return false;
    }

    // 3.x

    @Test
    public void httpClient3RecordsRequestAndHeaders() {
        start(false, "http.headers", "yes", "http.headers.include", "Accept,content-type,Authorization");
        FakeHc3Method method = new FakeHc3Method().requestHeader("Accept", "text/html")
            .requestHeader("Authorization", "Bearer SECRET").responseHeader("Content-Type", "text/plain");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("METHOD", method);
        rec.put("RET", 200);
        rec.put("T", 2000000L);

        fixture.run("APACHE_HTTPCLIENT3_EXECUTE", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals(attrs.toString(), "http://shop/items", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("OK", attrs.get("http.response.reason_phrase"));
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals("http", fixture.traceType());
        assertEquals("text/html", attrs.get("http.request.header.accept"));
        assertEquals("text/plain", attrs.get("http.response.header.content-type"));
        assertFalse("never captured", attrs.containsKey("http.request.header.authorization"));
        for (String k : new String[]{"RET", "http.url", "http.method", "http.status_code", "http.status_line"}) {
            assertFalse(k, attrs.containsKey(k));
        }
    }

    @Test
    public void noHeaderIsCopiedByDefault() {
        start(false);
        FakeHc3Method method = new FakeHc3Method().requestHeader("Accept", "text/html")
            .responseHeader("Content-Type", "text/plain");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("METHOD", method);

        fixture.run("APACHE_HTTPCLIENT3_EXECUTE", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        for (String k : fixture.traceAttrs().keySet()) {
            assertFalse(k, k.startsWith("http.request.header.") || k.startsWith("http.response.header."));
        }
    }

    @Test
    public void httpClient3WritesContextToAnEmptyMethod() {
        start(true);
        FakeHc3Method method = new FakeHc3Method();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("METHOD", method);
        rec.put("DTRACE", dtraceContext());

        fixture.run("APACHE_HTTPCLIENT3_EXECUTE", rec, SpyLib.ON_ENTER);

        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        assertEquals(expected.size(), method.getRequestHeaders().length);
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertTrue(e.toString(), has(method.getRequestHeaders(), e.getKey(), e.getValue()));
        }
    }

    @Test
    public void httpClient3KeepsAnExistingTraceparentAndLinksIt() {
        start(true);
        FakeHc3Method method = new FakeHc3Method().requestHeader("Traceparent", TRACEPARENT);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("METHOD", method);
        rec.put("DTRACE", dtraceContext());

        fixture.run("APACHE_HTTPCLIENT3_EXECUTE", rec, SpyLib.ON_ENTER);

        assertEquals(1, method.getRequestHeaders().length);
        assertTrue(has(method.getRequestHeaders(), "Traceparent", TRACEPARENT));
        assertEquals(LINK, fixture.traceAttrs().get("zorka.links"));
    }

    @Test
    public void httpClient3SkipsAMethodThatCannotBeWrittenWithOneDebugLineAndNoAgentError() {
        start(true, ReadOnlyCarriers.DEBUG_LOG, "DEBUG");
        final FakeHc3Method method = new FakeHc3Method().readOnly();

        ReadOnlyCarriers.assertSkipped(fixture, "APACHE_HTTPCLIENT3_EXECUTE", () -> {
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("METHOD", method);
            rec.put("DTRACE", dtraceContext());
            return rec;
        }, method::writes);

        assertEquals(0, method.getRequestHeaders().length);
    }

    @Test
    public void httpClient3AddsNoHeadersWithoutDtrace() {
        start(false);
        FakeHc3Method method = new FakeHc3Method();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("METHOD", method);
        rec.put("x-b3-traceid", "stray");

        fixture.run("APACHE_HTTPCLIENT3_EXECUTE", rec, SpyLib.ON_ENTER);

        assertEquals(0, method.getRequestHeaders().length);
    }

    @Test
    public void duplicateHeaderNamesKeepTheFirstValue() {
        start(false, "http.headers", "yes", "http.headers.include", "x");
        FakeHc3Method method = new FakeHc3Method().requestHeader("X", "1").requestHeader("X", "2");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("METHOD", method);
        rec.put("T", 2000000L);

        fixture.run("APACHE_HTTPCLIENT3_EXECUTE", rec, SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);

        assertEquals("1", fixture.traceAttrs().get("http.request.header.x"));
    }

    // 4.x

    @Test
    public void httpClient4RecordsRequestResponseAndConfiguredHeaders() {
        start(false, "http.headers", "yes", "http.headers.include", "Accept,content-type,x-absent");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeHc4Request().header("Accept", "text/html"));
        rec.put("TGT", new FakeHc4Host());
        rec.put("RESP", new FakeHc4Response().header("Content-Type", "text/plain"));
        rec.put("T", 2000000L);

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals(attrs.toString(), "POST", attrs.get("http.request.method"));
        assertEquals("a relative request-line URI gets the target in front",
            "https://shop.example.com:8443/orders", attrs.get("url.full"));
        assertEquals("shop.example.com", attrs.get("server.address"));
        assertEquals(8443, ((Number) attrs.get("server.port")).intValue());
        assertEquals("404", attrs.get("http.response.status_code"));
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals("http", fixture.traceType());
        assertEquals("text/html", attrs.get("http.request.header.accept"));
        assertEquals("text/plain", attrs.get("http.response.header.content-type"));
        for (String k : new String[]{"http.url", "http.method", "peer.host", "peer.port", "http.status_line",
            "http.response.reason_phrase", "http.header.in.accept", "http.header.out.content-type"}) {
            assertFalse(k, attrs.containsKey(k));
        }
        assertFalse(attrs.containsKey("http.request.header.x-absent"));
    }

    @Test
    public void httpClient4KeepsAnAbsoluteRequestLineUriAndTakesTheServerFromIt() {
        start(false);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeHc4Request().uri("http://other.example.org/a/b?x=1"));
        rec.put("TGT", new FakeHc4Host());

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER);

        assertEquals("no query", "http://other.example.org/a/b", fixture.traceAttrs().get("url.full"));
        assertEquals("other.example.org", fixture.traceAttrs().get("server.address"));
    }

    @Test
    public void httpClient4UrlFullHasNoUserinfoQueryOrFragment() {
        start(false);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeHc4Request().uri("http://u:p@h/x?q=1"));

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER);

        assertEquals("http://h/x", fixture.traceAttrs().get("url.full"));
        assertEquals("h", fixture.traceAttrs().get("server.address"));
    }

    @Test
    public void probesAreInTheClientGroup() {
        start(false, "http.client.instrument", "no");
        assertNull(fixture.sdefs().get("APACHE_HTTPCLIENT3_EXECUTE"));
        assertNull(fixture.sdefs().get("APACHE_HTTPCLIENT_4_DO_EXECUTE"));
    }

    @Test
    public void httpClient4WithoutATargetTakesTheServerFromAnAbsoluteUri() {
        start(false);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeHc4Request().uri("https://other.example.org/a"));

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("https://other.example.org/a", attrs.get("url.full"));
        assertEquals("other.example.org", attrs.get("server.address"));
        assertEquals("the default port of the scheme", 443, ((Number) attrs.get("server.port")).intValue());
    }

    @Test
    public void httpClient4WritesContextToAnEmptyRequest() {
        start(true);
        FakeHc4Request req = new FakeHc4Request();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", req);
        rec.put("TGT", new FakeHc4Host());
        rec.put("DTRACE", dtraceContext());

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER);

        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        assertEquals(expected.size(), req.getAllHeaders().length);
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertTrue(e.toString(), has(req.getAllHeaders(), e.getKey(), e.getValue()));
        }
    }

    @Test
    public void httpClient4SkipsARequestThatCannotBeWrittenWithOneDebugLineAndNoAgentError() {
        start(true, ReadOnlyCarriers.DEBUG_LOG, "DEBUG");
        final FakeHc4Request req = new FakeHc4Request().readOnly();

        ReadOnlyCarriers.assertSkipped(fixture, "APACHE_HTTPCLIENT_4_DO_EXECUTE", () -> {
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("REQ", req);
            rec.put("TGT", new FakeHc4Host());
            rec.put("DTRACE", dtraceContext());
            return rec;
        }, req::writes);

        assertEquals(0, req.getAllHeaders().length);
    }

    @Test
    public void httpClient4KeepsAnExistingTraceparentAndLinksIt() {
        start(true);
        FakeHc4Request req = new FakeHc4Request().header("traceparent", TRACEPARENT);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", req);
        rec.put("TGT", new FakeHc4Host());
        rec.put("DTRACE", dtraceContext());

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER);

        assertEquals(1, req.getAllHeaders().length);
        assertTrue(has(req.getAllHeaders(), "traceparent", TRACEPARENT));
        assertEquals(LINK, fixture.traceAttrs().get("zorka.links"));
    }

    @Test
    public void httpClient4AddsNoHeadersWithoutDtraceContext() {
        start(false);
        FakeHc4Request req = new FakeHc4Request();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", req);
        rec.put("TGT", new FakeHc4Host());
        rec.put("x-b3-traceid", "stray");

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER);

        assertEquals(0, req.getAllHeaders().length);
    }

    @Test
    public void traceKeyOffRecordsNothing() {
        start(true, "http.trace", "no");
        FakeHc4Request req = new FakeHc4Request();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", req);
        rec.put("TGT", new FakeHc4Host());
        rec.put("DTRACE", dtraceContext());

        fixture.run("APACHE_HTTPCLIENT_4_DO_EXECUTE", rec, SpyLib.ON_ENTER);

        assertNull(fixture.traceAttrs().get("url.full"));
        assertEquals(0, req.getAllHeaders().length);
        assertFalse(fixture.sdefs().isEmpty());
    }

    @Test
    public void zabbixActiveTagsTheHostWithTheClientTag() {
        start(false, "zabbix.active", "yes");
        assertTrue(fixture.createdModules().toString(), fixture.createdModules().contains("zabbix"));
    }

    @Test
    public void withoutZabbixActiveNoZabbixModuleIsCreated() {
        start(false);
        assertFalse(fixture.createdModules().toString(), fixture.createdModules().contains("zabbix"));
    }
}
