package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.HookResponse;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * What {@link HttpModule} reads of a servlet request ({@code servletRequest()}, {@code servletHeaders()}) and makes of
 * a client URL (metric address, {@code url.full}, {@code server.address}, {@code server.port}).
 */
public class HttpServletRequestUnitTest {

    private static final String[][] FIELDS = {{"getMethod", "METHOD"}, {"getRequestURI", "URI"},
        {"getScheme", "SCHEME"}, {"getServerName", "HOST"}, {"getServerPort", "PORT"}, {"getRemoteAddr", "PEER"},
        {"getProtocol", "PROTO"}, {"getHeader", "UA"}, {"getContentLengthLong", "REQ_SIZE"}};

    private InstrumentFixture fixture;
    private HttpModule http;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.http())
            .tracer(true).dtrace(true).modules("http", "test/http-ext").start();
        http = fixture.module(HttpModule.class);
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    /** A request whose getter {@code broken} throws; it notes the headers asked for. */
    public static class BrokenRequest extends FakeServletRequest {
        private final String broken;
        private final int port;
        private final List<String> asked = new ArrayList<String>();

        BrokenRequest(String broken, int port) {
            super("/x", "PUT", null);
            header("User-Agent", "ua/1");
            this.broken = broken;
            this.port = port;
        }

        private void check(String getter) {
            if (getter.equals(broken)) {
                throw new IllegalStateException(getter);
            }
        }

        @Override
        public String getRequestURI() {
            check("getRequestURI");
            return super.getRequestURI();
        }

        @Override
        public String getMethod() {
            check("getMethod");
            return super.getMethod();
        }

        @Override
        public String getHeader(String name) {
            asked.add(name);
            check("getHeader");
            return super.getHeader(name);
        }

        @Override
        public String getScheme() {
            check("getScheme");
            return super.getScheme();
        }

        @Override
        public String getServerName() {
            check("getServerName");
            return super.getServerName();
        }

        @Override
        public int getServerPort() {
            check("getServerPort");
            return port;
        }

        @Override
        public String getRemoteAddr() {
            check("getRemoteAddr");
            return super.getRemoteAddr();
        }

        @Override
        public String getProtocol() {
            check("getProtocol");
            return super.getProtocol();
        }

        @Override
        public long getContentLengthLong() {
            check("getContentLengthLong");
            return 17L;
        }
    }

    /** A request of Servlet 3.0: no {@code getContentLengthLong()}. */
    public static class OldRequest {
        public String getMethod() {
            return "GET";
        }

        public String getRequestURI() {
            return "/old";
        }

        public String getScheme() {
            return "http";
        }

        public String getServerName() {
            return "h";
        }

        public int getServerPort() {
            return 80;
        }

        public String getRemoteAddr() {
            return null;
        }

        public String getProtocol() {
            return "HTTP/1.0";
        }

        public String getHeader(String name) {
            return null;
        }
    }

    private Map<String, Object> read(Object req) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", req);
        assertSame(rec, http.servletRequest().process(rec));
        assertSame(req, rec.remove("REQ"));
        return rec;
    }

    private static Map<String, Object> all() {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("METHOD", "PUT");
        m.put("URI", "/x");
        m.put("SCHEME", "http");
        m.put("HOST", "shop.example");
        m.put("PORT", 8080);
        m.put("PEER", "10.1.2.3");
        m.put("PROTO", "HTTP/1.1");
        m.put("UA", "ua/1");
        m.put("REQ_SIZE", 17L);
        return m;
    }

    @Test
    public void aHealthyRequestGivesEveryFieldAndNoWarning() {
        try (LogCapture log = LogCapture.start()) {
            assertEquals(all(), read(new BrokenRequest(null, 8080)));
            assertEquals(Collections.emptyList(), log.lines(ZorkaLogLevel.WARN));
        }
    }

    @Test
    public void aGetterThatThrowsLeavesOnlyItsFieldUnset() {
        for (String[] f : FIELDS) {
            Map<String, Object> expected = all();
            expected.remove(f[1]);
            assertEquals(f[0], expected, read(new BrokenRequest(f[0], 8080)));
        }
    }

    @Test
    public void absentAndMissingValuesAreNotPut() {
        Map<String, Object> expected = new HashMap<String, Object>();
        expected.put("METHOD", "GET");
        expected.put("URI", "/old");
        expected.put("SCHEME", "http");
        expected.put("HOST", "h");
        expected.put("PORT", 80);
        expected.put("PROTO", "HTTP/1.0");
        assertEquals(expected, read(new OldRequest()));
        assertEquals("no request", Collections.singletonMap("REQ", null),
            http.servletRequest().process(new HashMap<String, Object>(Collections.singletonMap("REQ", null))));
    }

    private void serve(Object req) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", req);
        rec.put("RESP", new HookResponse(200, null));
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    @Test
    public void portZeroIsNoAttribute() {
        serve(new BrokenRequest(null, 0));
        Map<String, Object> attrs = fixture.traceAttrs();
        assertEquals("shop.example", attrs.get("server.address"));
        assertFalse(attrs.containsKey("server.port"));
        assertEquals(17L, attrs.get("http.request.body.size"));
        assertEquals("1.1", attrs.get("network.protocol.version"));
    }

    @Test
    public void everyContextHeaderIsAskedForOnce() {
        BrokenRequest req = new BrokenRequest(null, 80);
        serve(req);
        List<String> asked = new ArrayList<String>(req.asked);
        asked.retainAll(Tracer.CTX_HEADERS);
        assertEquals(Tracer.CTX_HEADERS, new HashSet<String>(asked));
        assertEquals(Tracer.CTX_HEADERS.size(), asked.size());
    }

    @Test
    public void headersOfACarrier() {
        FakeServletRequest req = new FakeServletRequest("/", "GET", null).header("traceparent", "00-1-2-01");
        assertEquals("00-1-2-01", http.servletHeaders().get(req, "traceparent"));
        assertNull(http.servletHeaders().get(req, "b3"));
        assertNull(http.servletHeaders().get(null, "b3"));
        assertNull(http.servletHeaders().get(new BrokenRequest("getHeader", 80), "b3"));
        assertNull(http.servletHeaders().get(new Object(), "b3"));
        http.servletHeaders().set(req, "b3", "x");
        assertNull(req.getHeader("b3"));
    }

    // client URLs

    private void url(Object url, String label, String full, String address, Integer port) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new HashMap<String, String>());
        rec.put("URL", url);
        rec.put("STATUS", 200);
        String key = "http.client.calls[GET," + label + ",200]";
        Object before = fixture.zabbix(key);
        fixture.run("HTTP_EXT_WIRE", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();
        String msg = String.valueOf(url);
        assertEquals(msg, full, attrs.get("url.full"));
        assertEquals(msg, address, attrs.get("server.address"));
        assertEquals(msg, port, attrs.get("server.port"));
        assertEquals(msg, ((Number) before).longValue() + 1, fixture.zabbix(key));
        assertEquals(msg, address, HttpModule.host(url));
        assertEquals(msg, full, HttpModule.fullUrl(url));
    }

    @Test
    public void addressAndAttributesOfClientUrls() throws Exception {
        url("https://u:p@api.example/v1?k=S#f", "api.example", "https://api.example/v1", "api.example", 443);
        url("http://h:81/a#f?x", "h", "http://h:81/a", "h", 81);
        url("http://h2", "h2", "http://h2", "h2", 80);
        url("ftp://h3/x", "h3", "ftp://h3/x", "h3", null);
        url(URI.create("http://u@h4:82/a?b"), "h4", "http://h4:82/a", "h4", 82);
        url(new URL("https://h5/a?b#c"), "h5", "https://h5/a", "h5", 443);
        url("http://a_b/x", "", "http://a_b/x", null, null);
        url("/relative?x", "", "/relative", null, null);
        url("http://bad host/x", "", "http://bad host/x", null, null);
        url("", "", "", null, null);
        url(null, "", null, null, null);
    }

    @Test
    public void anIpv6Address() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new HashMap<String, String>());
        rec.put("URL", "http://[::1]:8080/x");
        rec.put("STATUS", 200);
        fixture.run("HTTP_EXT_WIRE", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();
        assertEquals("[::1]", attrs.get("server.address"));
        assertEquals(8080, attrs.get("server.port"));
        assertEquals("[::1]", HttpModule.host("http://[::1]:8080/x"));
    }
}
