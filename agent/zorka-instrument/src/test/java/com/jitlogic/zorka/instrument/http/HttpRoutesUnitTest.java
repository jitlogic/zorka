package com.jitlogic.zorka.instrument.http;

import com.example.http.Ext;
import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Routes through the real dispatch: a route set by another Module ({@code test/http-ext}, {@code serverRoute}) is
 * the Span's {@code http.route} and the metric label; the Zabbix keys and discovery of {@code http.server}.
 */
public class HttpRoutesUnitTest {

    private HttpDispatchFixture f;

    @Before
    public void setUp() {
        f = HttpDispatchFixture.start(new String[]{"http"});
    }

    @After
    public void tearDown() {
        f.close();
    }

    private Map<String, Object> request(String uri, final String route) {
        final Ext ext = (Ext) f.instantiate("com.example.http.ExtCalls");
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate("com.example.http.TestServlet",
            (Runnable) () -> {
                if (route != null) {
                    ext.route(route);
                }
            });
        f.clear();
        servlet.service(new TestRequest("GET", uri), new TestResponse(200));
        List<TraceRecord> spans = f.spans();
        assertEquals(1, spans.size());
        return f.attrs(spans.get(0));
    }

    @Test
    public void routeIsTheSpanAttributeAndTheLabel() {
        Map<String, Object> attrs = request("/a/7", "/a/{id}");
        request("/a/8", "/a/{id}");

        assertEquals("/a/{id}", attrs.get("http.route"));
        assertEquals(2L, f.zabbix("http.server.calls[GET,/a/{id},200]"));
        assertEquals(2L, f.zabbix("http.server.calls[]"));
    }

    @Test
    public void requestWithoutRouteHasNoAttributeAndTheUnmatchedLabel() {
        Map<String, Object> attrs = request("/b", null);

        assertFalse(attrs.containsKey("http.route"));
        assertEquals(1L, f.zabbix("http.server.calls[GET,(unmatched),200]"));
        assertEquals(0L, f.zabbix("http.server.calls[GET,/b,200]"));
    }

    @Test
    public void discoveryListsMethodRouteAndStatus() {
        request("/a/7", "/a/{id}");
        request("/b", null);

        String json = String.valueOf(f.zabbix("http.server.discovery"));
        assertTrue(json, json.contains("{#METHOD}"));
        assertTrue(json, json.contains("{#ROUTE}"));
        assertTrue(json, json.contains("{#STATUS_CODE}"));
        assertTrue(json, json.contains("\\/a\\/{id}"));
        assertTrue(json, json.contains("(unmatched)"));
        assertEquals(2L, f.zabbix("http.server.calls[]"));
    }
}
