package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.apache.fake.FakeConnectorRequest;
import com.jitlogic.zorka.instrument.apache.fake.FakeConnectorResponse;
import com.jitlogic.zorka.instrument.http.fake.FakeCookie;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code CATALINA_HTTP} on fake connector objects, tracer and distributed tracing on. */
public class CatalinaModuleSmokeUnitTest {

    private static final String TRACE_ID = "463ac35c9f6413ad48485a3953bb6124";

    private InstrumentFixture fixture;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().tracer(true).dtrace(true).modules("apache/catalina")
            .prop("http.error.codes", "500")
            .prop("http.headers", "yes")
            .prop("http.headers.include", "Accept,Location,Set-Cookie")
            .prop("http.cookies", "yes")
            .prop("http.params", "yes")
            .prop("http.redir.errors", "/nowhere")
            .prop("agent.attrs.component", "web")
            .prop("agent.attrs.local.service", "shop")
            .start();
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    private static Map<String, Object> rec(FakeConnectorRequest req, FakeConnectorResponse resp) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", req);
        rec.put("RESP", resp);
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);
        return rec;
    }

    @Test
    public void requestIsTracedWithHeadersCookiesParamsAndRedirect() {
        FakeConnectorRequest req = new FakeConnectorRequest("/shop/cart", "POST", "alice");
        req.param("a", "1").param("b", "2")
            .cookies(new FakeCookie("x", "cx"))
            .header("Accept", "text/html", "text/plain")
            .header("x-b3-traceid", TRACE_ID)
            .header("x-b3-spanid", "a2fb4a1d1a96d312");
        FakeConnectorResponse resp = new FakeConnectorResponse(500)
            .header("Location", "/login")
            .header("Set-Cookie", "y=cy", "z=cz")
            .cookie("y", "cy");

        Map<String, Object> rec = rec(req, resp);
        fixture.run("CATALINA_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        assertEquals("context header in the record although not listed", TRACE_ID, rec.get("x-b3-traceid"));
        assertEquals("text/html", fixture.traceAttrs().get("http.request.header.accept"));

        rec = fixture.run("CATALINA_HTTP", rec(req, resp), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("/shop/cart", rec.get("URI"));
        assertEquals("500", rec.get("STATUS"));
        assertEquals("alice", rec.get("USER"));
        assertEquals("?a=1&b=2", rec.get("PARAMS"));
        assertEquals("/login", rec.get("REDIRECT"));
        assertTrue("error status marks the record", ((Integer) rec.get(".STAGES") & (1 << SpyLib.ON_ERROR)) != 0);

        assertEquals(attrs.toString(), "/shop/cart", attrs.get("url.path"));
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals("500", attrs.get("http.response.status_code"));
        assertEquals("alice", attrs.get("enduser.id"));
        assertEquals("SERVER", attrs.get("span.kind"));
        assertEquals("http", fixture.traceType());
        assertEquals("web", attrs.get("component"));
        assertEquals("shop", attrs.get("local.service"));
        assertEquals("1", attrs.get("http.request.param.a"));
        assertEquals("cx", attrs.get("http.request.cookie.x"));
        assertEquals("cy", attrs.get("http.response.cookie.y"));
        assertEquals("/login", attrs.get("http.response.header.location"));
        assertFalse("never captured", attrs.containsKey("http.response.header.set-cookie"));
        assertFalse(attrs.containsKey("http.request.header.x-b3-traceid"));
        assertFalse(attrs.containsKey("REDIRECT"));
        assertEquals("one call per request in the server duration metric", 2L, fixture.zabbix("http.server.calls[POST,(unmatched),500]"));
        assertEquals("a status error each", 2L, fixture.zabbix("http.server.errors[POST,(unmatched),500]"));
    }

    @Test
    public void okRequestWithoutLocationHasNoRedirect() {
        Map<String, Object> rec = fixture.run("CATALINA_HTTP",
            rec(new FakeConnectorRequest("/ok", "GET", null), new FakeConnectorResponse(200)),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        assertEquals("200", rec.get("STATUS"));
        assertNull(rec.get("REDIRECT"));
        assertEquals(0, (Integer) rec.get(".STAGES") & (1 << SpyLib.ON_ERROR));
    }
}
