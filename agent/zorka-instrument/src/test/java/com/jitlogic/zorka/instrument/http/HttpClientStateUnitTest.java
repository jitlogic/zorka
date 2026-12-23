package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Client state at chain level, on one thread, with the definitions of the fixture Module {@code test/http-ext}:
 * status and error rules, the metric labels, the slot. Nesting and injection: {@link HttpInterfaceUnitTest}.
 */
public class HttpClientStateUnitTest {

    private InstrumentFixture fixture;
    private HttpModule http;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.http())
            .tracer(true).modules("http", "test/http-ext").start();
        http = fixture.module(HttpModule.class);
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    private static Map<String, Object> rec(String url, Object status, Throwable ex) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new HashMap<String, String>());
        rec.put("URL", url);
        rec.put("STATUS", status);
        if (ex != null) {
            rec.put("EX", ex);
        }
        return rec;
    }

    private Map<String, Object> wire(String url, Object status, Throwable ex) {
        return fixture.run("HTTP_EXT_WIRE", rec(url, status, ex), SpyLib.ON_ENTER,
            ex != null ? SpyLib.ON_ERROR : SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    @Test
    public void wireOwnerSpanAndMetric() {
        wire("https://u:p@api.example/v1/x?k=SECRET", 200, null);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("http", fixture.traceType());
        assertEquals("https://api.example/v1/x", attrs.get("url.full"));
        assertEquals("api.example", attrs.get("server.address"));
        assertEquals(443, attrs.get("server.port"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertNull(attrs.get("error.type"));
        assertEquals(1L, fixture.zabbix("http.client.calls[GET,api.example,200]"));
        assertFalse(http.clientActive());
    }

    @Test
    public void statusFrom400IsTheErrorType() {
        wire("http://h/x", 404, null);

        assertEquals("404", fixture.traceAttrs().get("error.type"));
        assertEquals(1L, fixture.zabbix("http.client.errors[GET,h,404]"));
    }

    @Test
    public void exceptionIsTheErrorType() {
        wire("http://h/x", null, new java.io.IOException("reset"));

        assertEquals("java.io.IOException", fixture.traceAttrs().get("error.type"));
        assertEquals("reset", fixture.traceAttrs().get("exception.message"));
        assertEquals(1L, fixture.zabbix("http.client.errors[GET,h]"));
    }

    @Test
    public void aRecordThatHidesTheExceptionMessageKeepsTheErrorTypeAndTheMetric() {
        Map<String, Object> rec = rec("http://h/x", null, new java.io.IOException("Ticket ST-1 refused"));
        rec.put(HttpModule.F_HIDE_MESSAGE, true);
        fixture.run("HTTP_EXT_WIRE", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);

        assertEquals("java.io.IOException", fixture.traceAttrs().get("error.type"));
        assertNull(fixture.traceAttrs().get("exception.message"));
        assertEquals(1L, fixture.zabbix("http.client.errors[GET,h]"));
    }

    @Test
    public void aHiddenMessageStaysHiddenInTheSpansOfServersAndOtherClients() {
        fixture.close();
        fixture = InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.http())
            .tracer(true).modules("http", "test/http-ext", "servers/grizzly").start();
        Exception secret = new java.io.IOException("SECRET");
        Map<String, Object> rec = rec("http://h/x", null, secret);
        rec.put(HttpModule.F_HIDE_MESSAGE, true);
        fixture.run("HTTP_EXT_WIRE", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);
        Exception wrapped = new IllegalStateException("caused by SECRET", secret);

        wire("http://h/y", null, wrapped);
        assertEquals("java.lang.IllegalStateException", fixture.traceAttrs().get("error.type"));
        assertNull(fixture.traceAttrs().get("exception.message"));

        assertNull(grizzly(wrapped).get("exception.message"));
        assertEquals("boom", grizzly(new IllegalStateException("boom")).get("exception.message"));
        assertEquals("java.lang.IllegalStateException", fixture.traceAttrs().get("error.type"));
    }

    @Test
    public void aHiddenMessageStaysHiddenWithoutPlaceForAsyncSpans() {
        fixture.close();
        fixture = InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.http())
            .tracer(true).modules("http", "test/http-ext", "servers/grizzly").prop("tracer.async.max", "0").start();
        Exception secret = new java.io.IOException("SECRET");
        Map<String, Object> rec = rec("http://h/x", null, secret);
        rec.put(HttpModule.F_HIDE_MESSAGE, true);
        fixture.run("HTTP_EXT_WIRE", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);

        assertEquals("java.io.IOException", fixture.traceAttrs().get("error.type"));
        assertNull(fixture.traceAttrs().get("exception.message"));
        assertNull(grizzly(secret).get("exception.message"));
    }

    @Test
    public void aCallThatOwnsNoRequestStillHidesItsMessageFromTheOneAroundIt() {
        Exception secret = new IllegalStateException("SECRET");
        Map<String, Object> wire = fixture.run("HTTP_EXT_WIRE", rec("http://h/x", null, secret), SpyLib.ON_ENTER);
        Map<String, Object> inner = new HashMap<String, Object>();
        inner.put("EX", secret);
        inner.put(HttpModule.F_HIDE_MESSAGE, true);
        fixture.run("HTTP_EXT_OUTER_BARE", inner, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);
        fixture.run("HTTP_EXT_WIRE", wire, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);

        assertEquals("java.lang.IllegalStateException", fixture.traceAttrs().get("error.type"));
        assertNull(fixture.traceAttrs().get("exception.message"));
    }

    private void outerWithoutWire(String sdef, Exception ex) {
        Map<String, Object> rec = new HashMap<String, Object>();
        if (ex != null) {
            rec.put("EX", ex);
        }
        fixture.run(sdef, rec, SpyLib.ON_ENTER, ex != null ? SpyLib.ON_ERROR : SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    @Test
    public void anOuterRequestWithoutAWireCallIsACall() {
        outerWithoutWire("HTTP_EXT_OUTER_BARE", null); // its HTTP client may be one the agent does not see

        assertEquals(1L, fixture.zabbix("http.client.calls[]"));
        assertEquals(0L, fixture.zabbix("http.client.errors[]"));
    }

    @Test
    public void anOuterRequestThatMaySendNoHttpIsACallWithoutAWireCallOnlyWhenItFails() {
        outerWithoutWire("HTTP_EXT_OUTER_OPTIONAL", null);
        assertEquals(0L, fixture.zabbix("http.client.calls[]"));

        outerWithoutWire("HTTP_EXT_OUTER_OPTIONAL", new java.net.ConnectException("refused"));
        assertEquals(1L, fixture.zabbix("http.client.errors[]"));
        assertEquals("java.net.ConnectException", fixture.traceAttrs().get("error.type"));
    }

    private Map<String, Object> grizzly(Exception ex) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", java.util.Collections.singletonMap("request",
            java.util.Collections.singletonMap("requestURI", "/a")));
        rec.put("EX", ex);
        fixture.run("GRIZZLY_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);
        return fixture.traceAttrs();
    }

    @Test
    public void forcedFailureInTheErrorStillEndsTheClientAndTheNextOneRuns() {
        wire("http://h/x", null, new HttpServerStateUnitTest.FaultyException());

        assertEquals(HttpServerStateUnitTest.FaultyException.class.getName(), fixture.traceAttrs().get("error.type"));
        assertNull(fixture.traceAttrs().get("exception.message"));
        assertFalse(http.clientActive());

        wire("http://h/y", 200, null);
        assertEquals("http://h/y", fixture.traceAttrs().get("url.full"));
        assertEquals(1L, fixture.zabbix("http.client.calls[GET,h,200]"));
    }

    @Test
    public void innerWireRecordsReportToTheOuterRequest() {
        Map<String, Object> outer = fixture.run("HTTP_EXT_OUTER", rec("http://h/o", null, null), SpyLib.ON_ENTER);
        assertTrue(http.clientActive());
        Map<String, Object> w1 = wire("http://h/o", 503, null);
        Map<String, Object> w2 = wire("http://h/o", 200, null);
        assertNotNull(w1.get(HttpModule.F_WIRE_INNER));
        assertNotNull(w2.get(HttpModule.F_WIRE_INNER));
        outer.remove("STATUS");
        fixture.run("HTTP_EXT_OUTER", outer, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertFalse(http.clientActive());
        assertEquals("one call, the last wire status", 1L, fixture.zabbix("http.client.calls[]"));
        assertEquals(1L, fixture.zabbix("http.client.calls[GET,h,200]"));
    }

    @Test
    public void aDetachedSlotLeftWithoutSubmitEndsWithItsRequest() {
        Map<String, Object> outer = fixture.run("HTTP_EXT_OUTER", rec("http://h/o", 200, null), SpyLib.ON_ENTER);
        // two nested interceptor chains, neither of which restores the slot
        http.interceptorsBegin().process(new HashMap<String, Object>());
        http.interceptorsBegin().process(new HashMap<String, Object>());
        fixture.run("HTTP_EXT_OUTER", outer, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertFalse(http.clientActive());
        assertEquals(1L, fixture.zabbix("http.client.calls[GET,h,200]"));
    }

    @Test
    public void slotLeftOpenByAnEnterOnlyRunDoesNotBreakTheNextRequest() {
        fixture.run("HTTP_EXT_WIRE", rec("http://h/x", null, null), SpyLib.ON_ENTER);
        wire("http://h/y", 200, null);

        assertEquals(1L, fixture.zabbix("http.client.calls[GET,h,200]"));
        assertFalse(http.clientActive());
    }
}
