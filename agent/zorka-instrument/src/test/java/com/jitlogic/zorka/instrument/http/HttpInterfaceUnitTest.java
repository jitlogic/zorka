package com.jitlogic.zorka.instrument.http;

import com.example.http.Ext;
import com.example.http.Outer;
import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.example.http.Wire;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The HTTP span model's interface for other Modules, through the real {@code DispatchingSubmitter}: the fixture
 * Module {@code test/http-ext} (outside the {@code http} package) on instrumented fixture classes.
 */
public class HttpInterfaceUnitTest {

    private static final String SERVLET = "com.example.http.TestServlet";
    private static final String VALVE = "org.apache.catalina.core.StandardEngineValve";

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... modules) {
        f = HttpDispatchFixture.start(modules);
    }

    private Ext ext() {
        return (Ext) f.instantiate("com.example.http.ExtCalls");
    }

    private TraceRecord onlySpan() {
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    /** A servlet body setting one attribute with serverAttr and one with the keyed setter from a second thread. */
    private Runnable extBody(final Ext ext) {
        return () -> {
            final Object key = new Object();
            ext.attr("thread-value");
            ext.register(key);
            Thread t = new Thread(() -> ext.keyed(key, "keyed-value"));
            t.start();
            try {
                t.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    private static void assertExtAttrs(Map<String, Object> attrs) {
        assertEquals(attrs.toString(), "thread-value", attrs.get("ext.attr"));
        assertEquals(attrs.toString(), "keyed-value", attrs.get("ext.keyed"));
    }

    // (1) server attributes from another Module

    @Test
    public void attributesOfAnotherModuleUnderTheGenericServletProbe() {
        start("http");
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate(SERVLET, extBody(ext()));

        servlet.service(new TestRequest("GET", "/ext"), new TestResponse(200));

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertExtAttrs(attrs);
        assertEquals("/ext", attrs.get("url.path"));
        assertEquals("SERVER", attrs.get("span.kind"));
    }

    @Test
    public void attributesOfAnotherModuleUnderCatalinaWithANestedServlet() throws Exception {
        start("http", "apache/catalina");
        Object servlet = f.instantiate(SERVLET, extBody(ext()));
        Object valve = f.instantiate(VALVE, servlet);

        valve.getClass().getMethod("invoke", Object.class, Object.class)
            .invoke(valve, new TestRequest("GET", "/ext"), new TestResponse(200));

        assertExtAttrs(f.attrs(onlySpan()));
        assertEquals(1L, f.zabbix("http.server.calls[]"));
    }

    // (3) tracer.newAttr inside the service body

    @Test
    public void newAttrInServiceBodyLandsOnTheServerSpan() {
        start("http");
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate(SERVLET,
            (Runnable) () -> f.fixture().agent().getTracerLib().newAttr("app.body", "b"));

        servlet.service(new TestRequest("GET", "/body"), new TestResponse(200));

        assertEquals(1, f.traces().size());
        assertEquals("b", f.attrs(onlySpan()).get("app.body"));
    }

    // (2) outer and wire clients

    private Outer outer(Wire wire) {
        return (Outer) f.instantiate("com.example.http.OuterClient", wire);
    }

    private Wire wire(int... statuses) {
        return (Wire) f.instantiate("com.example.http.WireClient", (Object) statuses);
    }

    /** Runs the body in an instrumented servlet: the client calls get a server Span with a trace context above. */
    private void inServer(Runnable body) {
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate(SERVLET, body);
        servlet.service(new TestRequest("GET", "/front"), new TestResponse(200));
    }

    /** @return the one client Span (below the server Span of {@link #inServer}) */
    private TraceRecord clientSpan() {
        List<TraceRecord> spans = f.spans();
        TraceRecord client = null;
        for (TraceRecord s : spans) {
            if ("CLIENT".equals(f.attrs(s).get("span.kind"))) {
                assertNull("one client span: " + spans, client);
                client = s;
            }
        }
        assertNotNull("client span in " + spans, client);
        assertEquals(spans.toString(), 2, spans.size());
        return client;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> sent(Wire wire) throws Exception {
        return (List<Map<String, String>>) wire.getClass().getMethod("sent").invoke(wire);
    }

    @Test
    public void outerWithTwoWireCallsIsOneClientSpan() throws Exception {
        start("http");
        Wire wire = wire(503, 200);
        Map<String, String> headers = new HashMap<String, String>();

        int[] status = new int[1];
        Outer outer = outer(wire);
        inServer(() -> status[0] = outer.execute(headers, "http://svc:81/a?secret=1", 2));

        assertEquals(200, status[0]);
        Map<String, Object> attrs = f.attrs(clientSpan());
        assertEquals(attrs.toString(), 1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("http://svc:81/a", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(81, attrs.get("server.port"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
        assertNotNull("outer carrier injected", headers.get("traceparent"));
        for (Map<String, String> m : sent(wire)) {
            assertTrue("wire carrier untouched: " + m, m.isEmpty());
        }
    }

    @Test
    public void wireAloneIsItsOwnClientSpan() throws Exception {
        start("http");
        Wire wire = wire(200);
        Map<String, String> headers = new HashMap<String, String>();

        inServer(() -> wire.send(headers, "http://svc/w"));

        Map<String, Object> attrs = f.attrs(clientSpan());
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("http://svc/w", attrs.get("url.full"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertNotNull(headers.get("traceparent"));
    }

    @Test
    public void nestedOuterBeginPointsAreOneSpan() {
        start("http");
        Outer outer = outer(wire(200));
        inServer(() -> outer.executeNested(new HashMap<String, String>(), "http://svc/n", 1));

        clientSpan();
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void outerWithoutCarrierMakesEachWireCallInjectUnderTheClientSpan() throws Exception {
        f = HttpDispatchFixture.start(new String[]{"http"}, "tracer.propagation", "zipkin");
        Wire wire = wire(500, 201);

        Outer outer = outer(wire);
        inServer(() -> outer.executeNoHeaders("http://svc/x", 2, null));

        TraceRecord span = clientSpan();
        long spanId = span.getMarker().getDstate().getSpanId();
        List<Map<String, String>> carriers = sent(wire);
        assertEquals(2, carriers.size());
        for (Map<String, String> m : carriers) {
            assertEquals("parent of the wire request is the client Span: " + m,
                String.format("%016x", spanId), m.get("x-b3-spanid"));
        }
        assertEquals("both attempts carry the same context", carriers.get(0), carriers.get(1));
        assertEquals("201", f.attrs(span).get("http.response.status_code"));
        assertEquals(1, f.attrs(span).get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[POST,svc,201]"));
    }

    @Test
    public void outerWithoutCarrierInjectsW3cTraceparentIntoEachWireCarrier() throws Exception {
        start("http");
        Wire wire = wire(200, 200);

        Outer outer = outer(wire);
        inServer(() -> outer.executeNoHeaders("http://svc/x", 2, null));

        TraceRecord span = clientSpan();
        List<Map<String, String>> carriers = sent(wire);
        String tp = carriers.get(0).get("traceparent");
        assertNotNull(tp);
        assertEquals(tp, carriers.get(1).get("traceparent"));
        assertEquals(tp, span.getMarker().getDstate().getTraceIdHex(), tp.split("-")[1]);
        // the parent-id of the traceparent is the client Span's own id, as an outer carrier would get it
        assertEquals("parent of the wire request is the client Span: " + tp,
            span.getMarker().getDstate().getSpanIdHex(), tp.split("-")[2]);
    }

    @Test
    public void appSetTraceparentOnTheWireCarrierIsKeptAndLinked() throws Exception {
        start("http");
        Wire wire = wire(200);
        String app = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

        Outer outer = outer(wire);
        inServer(() -> outer.executeNoHeaders("http://svc/x", 1, app));

        assertEquals("no header was set on the wire carrier",
            Collections.singletonMap("traceparent", app), sent(wire).get(0));
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331",
            f.attrs(clientSpan()).get("zorka.links"));
    }

    @Test
    public void outerWithoutUrlTakesMethodAndUrlOfTheFirstWireCall() throws Exception {
        start("http");
        Wire wire = wire(503, 200);
        Outer outer = outer(wire);
        inServer(() -> outer.executeBare(null, "http://svc:81/a?secret=1", "http://other/b"));

        TraceRecord span = clientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:81/a", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(81, attrs.get("server.port"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        for (Map<String, String> m : sent(wire)) {
            assertEquals(span.getMarker().getDstate().getSpanIdHex(), m.get("traceparent").split("-")[2]);
        }
    }

    @Test
    public void outerWithAUrlKeepsItsOwnMethodAndUrl() {
        start("http");
        Wire wire = wire(200);
        Wire elsewhere = (headers, url) -> wire.send(headers, "http://elsewhere/w");
        Outer outer = outer(elsewhere);
        inServer(() -> outer.executeNoHeaders("http://svc/x", 1, null));

        Map<String, Object> attrs = f.attrs(clientSpan());
        assertEquals("http://svc/x", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals(1L, f.zabbix("http.client.calls[POST,svc,200]"));
    }

    @Test
    public void aRetryReusingItsCarrierIsNotLinkedToItsOwnContext() {
        start("http");
        Map<String, String> headers = new HashMap<String, String>();
        Outer outer = outer(wire(503, 200));
        inServer(() -> outer.executeBare(headers, "http://svc/a", "http://svc/a"));

        TraceRecord span = clientSpan();
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), headers.get("traceparent").split("-")[2]);
        assertNull(f.attrs(span).get("zorka.links"));
    }

    @Test
    public void clientActiveOnlyInsideARequest() {
        start("http");
        HttpModule http = f.fixture().module(HttpModule.class);
        final boolean[] seen = new boolean[1];
        Wire probe = (headers, url) -> {
            seen[0] = http.clientActive();
            return 200;
        };
        outer(probe).execute(new HashMap<String, String>(), "http://svc/a", 1);

        assertTrue(seen[0]);
        assertFalse(http.clientActive());
    }
}
