package com.jitlogic.zorka.instrument.http;

import com.example.http.TestExchange;
import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * One server Span per request through the real {@code DispatchingSubmitter}: each container begin point with a
 * servlet nested inside it, the javax and jakarta servlets alone, an excluded path, and the incoming trace context
 * read through each container's carrier with header capture off.
 */
public class HttpOneServerSpanUnitTest {

    private static final String SERVLET = "com.example.http.TestServlet";
    private static final String JAKARTA_SERVLET = "com.example.http.TestJakartaServlet";
    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String PARENT = "b7ad6b7169203331";
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-" + PARENT + "-01";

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

    private Object servlet() {
        return f.instantiate(SERVLET, (Runnable) null);
    }

    private void catalina(TestRequest req) throws Exception {
        Object valve = f.instantiate("org.apache.catalina.core.StandardEngineValve", servlet());
        valve.getClass().getMethod("invoke", Object.class, Object.class).invoke(valve, req, new TestResponse(200));
    }

    private void jetty(TestRequest req) throws Exception {
        Object handler = f.instantiate("org.eclipse.jetty.servlet.ServletHandler", servlet());
        handler.getClass().getMethod("doHandle", String.class, Object.class, Object.class, Object.class)
            .invoke(handler, req.getRequestURI(), req, req, new TestResponse(200));
    }

    private void undertow(TestRequest req) {
        Object r = f.invokeStatic("io.undertow.server.Connectors", "executeRootHandler", servlet(),
            new TestExchange(req, new TestResponse(200)));
        if (r instanceof Throwable) {
            throw new AssertionError("dispatch failed", (Throwable) r);
        }
    }

    private TraceRecord oneSpanAndOneCall() {
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        assertEquals(1L, f.zabbix("http.server.calls[]"));
        assertEquals("http", f.type(spans.get(0)));
        return spans.get(0);
    }

    @Test
    public void catalinaWithANestedServlet() throws Exception {
        start("http", "apache/catalina");
        catalina(new TestRequest("GET", "/c"));

        TraceRecord span = oneSpanAndOneCall();
        assertEquals("/c", f.attrs(span).get("url.path"));
        assertEquals("200", f.attrs(span).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.server.calls[GET,(unmatched),200]"));
    }

    @Test
    public void jettyWithANestedServlet() throws Exception {
        start("http", "servers/jetty");
        jetty(new TestRequest("POST", "/j"));

        TraceRecord span = oneSpanAndOneCall();
        assertEquals("/j", f.attrs(span).get("url.path"));
        assertEquals("POST", f.attrs(span).get("http.request.method"));
    }

    @Test
    public void undertowWithANestedServlet() {
        start("http", "servers/undertow");
        undertow(new TestRequest("PUT", "/u").header("User-Agent", "ua/1"));

        TraceRecord span = oneSpanAndOneCall();
        assertEquals("/u", f.attrs(span).get("url.path"));
        assertEquals("PUT", f.attrs(span).get("http.request.method"));
        assertEquals("localhost", f.attrs(span).get("server.address"));
        assertEquals("ua/1", f.attrs(span).get("user_agent.original"));
        assertEquals(12L, f.attrs(span).get("http.request.body.size"));
    }

    @Test
    public void javaxServletAlone() {
        start("http");
        ((javax.servlet.Servlet) servlet()).service(new TestRequest("GET", "/x"), new TestResponse(200));

        TraceRecord span = oneSpanAndOneCall();
        assertEquals("127.0.0.1", f.attrs(span).get("client.address"));
        assertEquals("1.1", f.attrs(span).get("network.protocol.version"));
        assertEquals("test servlet", f.attrs(span).get("servlet.info"));
    }

    @Test
    public void jakartaServletAlone() {
        start("http");
        jakarta.servlet.Servlet s = (jakarta.servlet.Servlet) f.instantiate(JAKARTA_SERVLET, (Runnable) null);
        s.service(new TestRequest("GET", "/y"), new TestResponse(204));

        TraceRecord span = oneSpanAndOneCall();
        assertEquals("204", f.attrs(span).get("http.response.status_code"));
    }

    @Test
    public void excludedPathHasNoSpanNoMetricAndNoNestedSpan() throws Exception {
        start("http", "apache/catalina");
        catalina(new TestRequest("GET", "/actuator/prometheus"));

        assertEquals(f.spans().toString(), 0, f.spans().size());
        assertEquals(0L, f.zabbix("http.server.calls[]"));
    }

    // traceparent with header capture off

    private void assertContinuesTheIncomingTrace() {
        TraceRecord span = oneSpanAndOneCall();
        DTraceContext ds = span.getMarker().getDstate();
        assertNotNull("distributed context", ds);
        assertEquals(TRACE_ID, ds.getTraceIdHex());
        assertEquals(Long.parseUnsignedLong(PARENT, 16), ds.getParentId());
        for (String k : f.attrs(span).keySet()) {
            assertFalse(k, k.startsWith("http.request.header."));
        }
    }

    @Test
    public void catalinaReadsTraceparentThroughItsCarrier() throws Exception {
        start("http", "apache/catalina");
        catalina(new TestRequest("GET", "/t").header("traceparent", TRACEPARENT));
        assertContinuesTheIncomingTrace();
    }

    @Test
    public void jettyReadsTraceparentThroughItsCarrier() throws Exception {
        start("http", "servers/jetty");
        jetty(new TestRequest("GET", "/t").header("Traceparent", TRACEPARENT));
        assertContinuesTheIncomingTrace();
    }

    @Test
    public void undertowReadsTraceparentThroughItsCarrier() {
        start("http", "servers/undertow");
        undertow(new TestRequest("GET", "/t").header("traceparent", TRACEPARENT));
        assertContinuesTheIncomingTrace();
    }

    @Test
    public void servletReadsTraceparentThroughItsCarrier() {
        start("http");
        ((javax.servlet.Servlet) servlet()).service(new TestRequest("GET", "/t").header("traceparent", TRACEPARENT),
            new TestResponse(200));
        assertContinuesTheIncomingTrace();
    }
}
