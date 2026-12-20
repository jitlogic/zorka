package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeCookie;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code SERVLET_HTTP} chains on fake servlet objects, tracer and distributed tracing on. */
public class HttpModuleSmokeUnitTest {

    private static final String TRACE_ID = "463ac35c9f6413ad48485a3953bb6124";

    private InstrumentFixture fixture;

    private void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules("http")
            .prop("http.error.codes", "500")
            .prop("agent.attrs.component", "web")
            .prop("agent.attrs.local.service", "shop");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
    }

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private static Map<String, Object> rec(FakeServletRequest req, FakeServletResponse resp) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", req);
        rec.put("RESP", resp);
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);
        return rec;
    }

    private Map<String, Object> call(FakeServletRequest req, FakeServletResponse resp) {
        return fixture.run("SERVLET_HTTP", rec(req, resp), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    private static FakeServletRequest fullRequest() {
        return new FakeServletRequest("/shop/cart", "POST", "alice")
            .param("a", "1").param("b", "2", "3")
            .cookies(new FakeCookie("x", "cx"))
            .header("Accept", "text/html", "text/plain")
            .header("User-Agent", "curl/8")
            .header("X-B3-TraceId", TRACE_ID)
            .header("X-B3-SpanId", "a2fb4a1d1a96d312");
    }

    private static FakeServletResponse fullResponse() {
        return new FakeServletResponse(500)
            .header("Location", "/login", "/other")
            .header("Cache-Control", "no-cache")
            .cookie("y", "cy");
    }

    @Test
    public void serverSpanWithRequestAttributesAndNothingCapturedAtDefaults() {
        start();
        Map<String, Object> rec = call(fullRequest(), fullResponse());
        Map<String, Object> attrs = fixture.traceAttrs();

        assertNotNull(rec);
        assertEquals("/shop/cart", rec.get("URI"));
        assertEquals("500", rec.get("STATUS"));
        assertEquals(TRACE_ID, rec.get("x-b3-traceid"));
        assertTrue("error status marks the record", ((Integer) rec.get(".STAGES") & (1 << SpyLib.ON_ERROR)) != 0);

        assertEquals("http", fixture.traceType());
        assertEquals(attrs.toString(), "/shop/cart", attrs.get("url.path"));
        assertEquals("500", attrs.get("http.response.status_code"));
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals("http", attrs.get("url.scheme"));
        assertEquals("shop.example", attrs.get("server.address"));
        assertEquals(8080, attrs.get("server.port"));
        assertEquals("10.1.2.3", attrs.get("client.address"));
        assertEquals("1.1", attrs.get("network.protocol.version"));
        assertEquals("curl/8", attrs.get("user_agent.original"));
        assertNull("no body size for -1", attrs.get("http.request.body.size"));
        assertEquals("500", attrs.get("error.type"));
        assertEquals("alice", attrs.get("enduser.id"));
        assertEquals("fake servlet", attrs.get("servlet.info"));
        assertEquals("SERVER", attrs.get("span.kind"));
        assertEquals("web", attrs.get("component"));
        assertEquals("shop", attrs.get("local.service"));
        for (String k : attrs.keySet()) {
            assertFalse(k, k.startsWith("http.request.header.") || k.startsWith("http.response.header.")
                || k.startsWith("http.request.cookie.") || k.startsWith("http.response.cookie.")
                || k.startsWith("http.request.param.") || k.equals("http.route"));
        }
    }

    @Test
    public void captureWhenEnabled() {
        start("http.params", "yes", "http.cookies", "yes", "http.headers", "yes",
            "http.headers.include", "Accept,Cache-Control,Location", "http.redir.errors", "/login");
        Map<String, Object> rec = call(fullRequest(), fullResponse());
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("?a=1&b=2", rec.get("PARAMS"));
        assertEquals("/login", rec.get("REDIRECT"));
        assertEquals("1", attrs.get("http.request.param.a"));
        assertEquals("2", attrs.get("http.request.param.b"));
        assertEquals("cx", attrs.get("http.request.cookie.x"));
        assertEquals("cy", attrs.get("http.response.cookie.y"));
        assertEquals("text/html", attrs.get("http.request.header.accept"));
        assertEquals("no-cache", attrs.get("http.response.header.cache-control"));
        assertEquals("/login", attrs.get("http.response.header.location"));
        assertNull(attrs.get("http.request.header.user-agent"));
    }

    @Test
    public void redirectIsReadForRedirErrorsWithoutHeaderCapture() {
        start("http.redir.errors", "/login");
        Map<String, Object> rec = call(fullRequest(), fullResponse());

        assertEquals("/login", rec.get("REDIRECT"));
        assertNull(fixture.traceAttrs().get("http.response.header.location"));
    }

    @Test
    public void methodOtherThanTheRfcOnesIsOtherInTheMetricAndKeptInTheSpan() {
        start();
        call(new FakeServletRequest("/a", "FOO", null), new FakeServletResponse(200));

        assertEquals("FOO", fixture.traceAttrs().get("http.request.method"));
        assertEquals(1L, fixture.zabbix("http.server.calls[_OTHER,(unmatched),200]"));
    }

    @Test
    public void oneCallOfTheServerDurationMetricPerRequest() {
        start();
        call(new FakeServletRequest("/a", "GET", null), new FakeServletResponse(404));

        assertEquals(1L, fixture.zabbix("http.server.calls[GET,(unmatched),404]"));
        assertEquals(0L, fixture.zabbix("http.server.calls[GET,(unmatched),200]"));
    }

    @Test
    public void okStatusIsNotAnError() {
        start();
        Map<String, Object> rec = call(new FakeServletRequest("/ok", "GET", null), new FakeServletResponse(200));

        assertEquals("200", rec.get("STATUS"));
        assertNull(rec.get("REDIRECT"));
        assertEquals(0, (Integer) rec.get(".STAGES") & (1 << SpyLib.ON_ERROR));
        assertEquals("200", fixture.traceAttrs().get("http.response.status_code"));
        assertNull(fixture.traceAttrs().get("error.type"));
    }

    @Test
    public void excludedPathHasNoSpanNoStateAndNoMetric() {
        start();
        Map<String, Object> rec = fixture.run("SERVLET_HTTP",
            rec(new FakeServletRequest("/actuator/prometheus", "GET", null), new FakeServletResponse(200)),
            SpyLib.ON_ENTER);

        assertNull(rec);
        assertNull(fixture.traceType());
        assertEquals(0L, fixture.zabbix("http.server.calls[]"));
        assertFalse(fixture.module(HttpModule.class).serverActive());
    }
}
