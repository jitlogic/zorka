package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeCookie;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code SERVLET_HTTP} enter and submit chains on fake servlet objects, tracer and distributed tracing on. */
public class HttpModuleSmokeUnitTest {

    private static final String TRACE_ID = "463ac35c9f6413ad48485a3953bb6124";

    private InstrumentFixture fixture;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().tracer(true).dtrace(true).modules("http")
            .prop("http.instrument.servlet", "yes")
            .prop("http.error.codes", "500")
            .prop("agent.attrs.component", "web")
            .prop("agent.attrs.local.service", "shop")
            .start();
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    private Map<String, Object> rec(FakeServletRequest req, FakeServletResponse resp) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", req);
        rec.put("RESP", resp);
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);
        return rec;
    }

    @Test
    public void enterAndSubmitFillRecordAndTrace() {
        FakeServletRequest req = new FakeServletRequest("/shop/cart", "POST", "alice")
            .param("a", "1").param("b", "2", "3")
            .cookies(new FakeCookie("x", "cx"))
            .header("Accept", "text/html", "text/plain")
            .header("X-B3-TraceId", TRACE_ID)
            .header("X-B3-SpanId", "a2fb4a1d1a96d312");
        FakeServletResponse resp = new FakeServletResponse(500)
            .header("Location", "/login", "/other")
            .header("Cache-Control", "no-cache")
            .cookie("y", "cy");

        Map<String, Object> rec = fixture.run("SERVLET_HTTP", rec(req, resp), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertNotNull(rec);
        assertEquals("/shop/cart", rec.get("URI"));
        assertEquals("500", rec.get("STATUS"));
        assertEquals("alice", rec.get("USER"));
        assertEquals("?a=1&b=2", rec.get("PARAMS"));
        assertEquals("/login", rec.get("REDIRECT"));
        assertEquals(TRACE_ID, rec.get("x-b3-traceid"));
        assertTrue("error status marks the record", ((Integer) rec.get(".STAGES") & (1 << SpyLib.ON_ERROR)) != 0);

        assertEquals(attrs.toString(), "/shop/cart", attrs.get("url.path"));
        assertEquals("500", attrs.get("http.response.status_code"));
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals("alice", attrs.get("enduser.id"));
        assertEquals("fake servlet", attrs.get("servlet.info"));
        assertEquals("SERVER", attrs.get("span.kind"));
        assertEquals("http", fixture.traceType());
        assertEquals("web", attrs.get("component"));
        assertEquals("shop", attrs.get("local.service"));
        assertEquals("1", attrs.get("http.request.param.a"));
        assertEquals("2", attrs.get("http.request.param.b"));
        assertEquals("cx", attrs.get("http.request.cookie.x"));
        assertEquals("cy", attrs.get("http.response.cookie.y"));
        assertEquals("text/html", attrs.get("http.request.header.accept"));
        assertEquals("no-cache", attrs.get("http.response.header.cache-control"));
        assertEquals("/login", attrs.get("http.response.header.location"));
        for (String k : attrs.keySet()) {
            assertFalse(k, k.startsWith("http.header.") || k.startsWith("http.cookie.") || k.startsWith("http.param.")
                || k.equals("http.url") || k.equals("http.method") || k.equals("http.status_code")
                || k.equals("http.user") || k.equals("REDIRECT"));
        }
    }

    @Test
    public void methodOtherThanTheRfcOnesIsOtherInTheMetricAndKeptInTheSpan() {
        FakeServletRequest req = new FakeServletRequest("/a", "FOO", null);
        Map<String, Object> rec = fixture.run("SERVLET_HTTP", rec(req, new FakeServletResponse(200)),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals("_OTHER", rec.get("METHOD_LABEL"));
        assertEquals("FOO", fixture.traceAttrs().get("http.request.method"));
        assertEquals(1L, fixture.zabbix("http.server.calls[_OTHER,200]"));
    }

    @Test
    public void oneCallOfTheServerDurationMetricPerRequest() {
        fixture.run("SERVLET_HTTP", rec(new FakeServletRequest("/a", "GET", null), new FakeServletResponse(404)),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals(1L, fixture.zabbix("http.server.calls[GET,404]"));
        assertEquals(0L, fixture.zabbix("http.server.calls[GET,200]"));
    }

    @Test
    public void okStatusIsNotAnErrorAndNoRedirectWithoutLocation() {
        Map<String, Object> rec = fixture.run("SERVLET_HTTP",
            rec(new FakeServletRequest("/ok", "GET", null), new FakeServletResponse(200)),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals("200", rec.get("STATUS"));
        assertEquals("", rec.get("PARAMS"));
        assertNull(rec.get("REDIRECT"));
        assertEquals(0, (Integer) rec.get(".STAGES") & (1 << SpyLib.ON_ERROR));
        assertEquals("200", fixture.traceAttrs().get("http.response.status_code"));
    }
}
