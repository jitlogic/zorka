package com.jitlogic.zorka.instrument.libs.webflux;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Servlet-hosted WebFlux: the servlet's server Span is the request's Span; no Async Span is begun, and route and
 * handler land on the servlet Span (through {@code webExchange}'s fallback to the native servlet request).
 */
public class WebFluxServletHostedUnitTest extends WebFluxTestBase {

    @Test
    public void routeAndHandlerLandOnTheServletSpanAndNoAsyncSpanBegins() {
        start();
        Map<?, ?> r = (Map<?, ?>) call("servletHosted", spec("uri", "/webflux/items/5", "route", "/webflux/items/{id}",
            "action", "ok"), new TestRequest("GET", "/webflux/items/5"), new TestResponse(200));

        assertNotNull(r.get("ops"));
        List<TraceRecord> spans = serverSpans();
        assertEquals(describe(out), 1, spans.size());
        Map<String, Object> a = attrs(spans.get(0));
        assertEquals("http", name(spans.get(0).getMarker().getTraceId()));
        assertEquals("/webflux/items/5", a.get("url.path"));
        assertEquals("/webflux/items/{id}", a.get("http.route"));
        assertEquals("com.example.webflux.ItemsController.item", a.get("code.function.name"));
        assertNull("no async outcome on a servlet request", a.get("zorka.http.async.outcome"));
        assertEquals(1L, calls("GET,/webflux/items/{id},200"));
        assertEquals(0.0, active(), 0.0);
    }
}
