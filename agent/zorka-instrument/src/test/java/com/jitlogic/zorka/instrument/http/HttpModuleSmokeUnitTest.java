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

        assertEquals(attrs.toString(), "/shop/cart", attrs.get("http.url"));
        assertEquals("500", attrs.get("http.status_code"));
        assertEquals("POST", attrs.get("http.method"));
        assertEquals("alice", attrs.get("http.user"));
        assertEquals("fake servlet", attrs.get("http.servlet.info"));
        assertEquals("web", attrs.get("component"));
        assertEquals("shop", attrs.get("local.service"));
        assertEquals("1", attrs.get("http.param.a"));
        assertEquals("2", attrs.get("http.param.b"));
        assertEquals("cx", attrs.get("http.cookie.in.x"));
        assertEquals("cy", attrs.get("http.cookie.out.y"));
        assertEquals("text/html", attrs.get("http.header.in.Accept.0"));
        assertFalse(attrs.containsKey("http.header.in.Accept.1"));
        assertEquals("no-cache", attrs.get("http.header.out.Cache-Control.0"));
        assertEquals("/login", attrs.get("http.header.out.Location.0"));
        assertEquals("/login", attrs.get("REDIRECT"));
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
        assertEquals("200", fixture.traceAttrs().get("http.status_code"));
    }
}
