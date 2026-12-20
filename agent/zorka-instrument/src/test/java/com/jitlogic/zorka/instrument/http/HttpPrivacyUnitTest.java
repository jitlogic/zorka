package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeCookie;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.net.URI;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** Privacy rules of the HTTP span model, at chain level: header include list, never-list, URLs. */
public class HttpPrivacyUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private Map<String, Object> run(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("http");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();

        FakeServletRequest req = new FakeServletRequest("/p", "GET", null)
            .param("t", "SECRET1")
            .cookies(new FakeCookie("s", "SECRET2"))
            .header("Authorization", "Bearer SECRET3")
            .header("Proxy-Authorization", "Basic SECRET5")
            .header("Cookie", "s=SECRET2")
            .header("X-Test", "v");
        FakeServletResponse resp = new FakeServletResponse(200).header("Set-Cookie", "s=SECRET6")
            .header("Location", "/next");

        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", req);
        rec.put("RESP", resp);
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        return fixture.traceAttrs();
    }

    private static void assertNoSecret(Map<String, Object> attrs) {
        for (Map.Entry<String, Object> e : attrs.entrySet()) {
            assertFalse(e.toString(), String.valueOf(e.getValue()).contains("SECRET"));
        }
    }

    @Test
    public void defaultsCaptureNoHeaderCookieOrParameter() {
        Map<String, Object> attrs = run();
        assertNoSecret(attrs);
        assertNull(attrs.get("http.request.header.x-test"));
        assertNull(attrs.get("http.response.header.location"));
    }

    @Test
    public void includeListCapturesOnlyListedNamesWithoutTheNeverList() {
        Map<String, Object> attrs = run("http.headers", "yes",
            "http.headers.include", "x-test,authorization,cookie,Proxy-Authorization,set-cookie");
        assertNoSecret(attrs);
        assertEquals("v", attrs.get("http.request.header.x-test"));
        for (String k : attrs.keySet()) {
            assertTrue(k, !k.startsWith("http.request.header.") || k.equals("http.request.header.x-test"));
            assertFalse(k, k.startsWith("http.response.header."));
        }
    }

    @Test
    public void locationOnlyWhenListed() {
        assertEquals("/next", run("http.headers", "yes", "http.headers.include", "location")
            .get("http.response.header.location"));
    }

    @Test
    public void fullUrlDropsUserinfoQueryAndFragment() {
        assertEquals("http://h/x", HttpModule.fullUrl("http://u:p@h/x?q=1"));
        assertEquals("https://h:8443/a/b", HttpModule.fullUrl("https://h:8443/a/b#frag"));
        assertEquals("http://h", HttpModule.fullUrl("http://user@h?x=y#z"));
        assertEquals("http://h/p@x", HttpModule.fullUrl("http://h/p@x"));
        assertEquals("/rel/path", HttpModule.fullUrl("/rel/path?q"));
        assertEquals("http://h/x", HttpModule.fullUrl(URI.create("http://u:p@h/x?q=1#f")));
        assertNull(HttpModule.fullUrl(null));
    }

    @Test
    public void fullUrlOfAUrlObject() throws Exception {
        assertEquals("http://h:81/x", HttpModule.fullUrl(new URL("http://a:b@h:81/x?y=z")));
    }

    @Test
    public void hostOfAClientUrl() {
        assertEquals("h", HttpModule.host("http://u:p@h:81/x?q=1"));
        assertNull(HttpModule.host("/rel"));
        assertNull(HttpModule.host(null));
    }
}
