package com.jitlogic.zorka.instrument.spring.cloud;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.libs.webflux.WebFluxTestBase;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.Test;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.*;

/**
 * Probes {@code GATEWAY_WEBFLUX_ROUTE} and {@code GATEWAY_MVC_ROUTE}: the id of the matched gateway route on the
 * server Span and in the metric {@code gateway.route.request.duration}. Everything else of the request is WEB's.
 */
public class GatewayProbesUnitTest extends WebFluxTestBase {

    private static final String ID = "gateway.route.id";

    /** The real dispatch of routes of Gateway Server MVC, in an instrumented servlet. */
    private static final class Mvc implements AutoCloseable {
        final HttpDispatchFixture f = HttpDispatchFixture.start(new String[]{"http", "spring/cloud"});

        @SuppressWarnings("unchecked")
        RouterFunction<Object> route(String id, boolean matches) {
            HandlerFunction<Object> handler = r -> "proxied";
            RouterFunction<Object> delegate = r -> matches ? Optional.of(handler) : Optional.empty();
            return (RouterFunction<Object>) f.instantiate(
                "org.springframework.cloud.gateway.server.mvc.handler.GatewayDelegatingRouterFunction", delegate, id);
        }

        /** One servlet request that asks the routes in turn; @return the attributes of its server Span */
        @SafeVarargs
        final Map<String, Object> serve(RouterFunction<Object>... routes) {
            f.clear();
            ((javax.servlet.Servlet) f.instantiate("com.example.http.TestServlet", (Runnable) () -> {
                for (RouterFunction<Object> r : routes) {
                    r.route(new ServerRequest() {
                    });
                }
            })).service(new TestRequest("GET", "/downstream/x"), new TestResponse(200));
            List<TraceRecord> spans = f.spans();
            assertEquals(spans.toString(), 1, spans.size());
            return f.attrs(spans.get(0));
        }

        long calls(String id) {
            return ((Number) f.zabbix("gateway.route.calls[" + id + "]")).longValue();
        }

        @Override
        public void close() {
            f.close();
        }
    }

    private void startGateway() {
        startWith(new String[]{"http", "libs/webflux", "spring/cloud"});
    }

    private long routeCalls(String id) {
        return ((Number) f.zabbix("gateway.route.calls[" + id + "]")).longValue();
    }

    @Test
    public void webFluxRouteOfADecoratedExchangeIsOnTheServerSpanAndCountsOneCall() {
        startGateway();
        Map<String, Object> r = serve("uri", "/downstream/x", "gateway", "proxied", "gatewayRoute", new Route("echo"));

        assertEquals("proxied", r.get("body"));
        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("echo", a.get(ID));
        assertNull("the id is no URI template", a.get("http.route"));
        assertEquals(1L, routeCalls("echo"));
        assertEquals(1L, routeCalls(""));
        assertEquals(1L, calls("GET,(unmatched),200"));
    }

    @Test
    public void webFluxRouteOfAServletHostedGatewayIsOnTheServletSpan() {
        startGateway();
        call("servletHosted", spec("uri", "/downstream/x", "gateway", "proxied", "gatewayRoute", new Route("echo")),
            new TestRequest("GET", "/downstream/x"), new TestResponse(200));

        assertEquals("echo", attrs(onlyServerSpan()).get(ID));
        assertEquals(1L, routeCalls("echo"));
    }

    @Test
    public void webFluxExchangeWithoutARouteSetsNothing() {
        startGateway();
        serve("uri", "/downstream/x", "gateway", "proxied");

        assertFalse(attrs(onlyServerSpan()).containsKey(ID));
        assertEquals(0L, routeCalls(""));
        assertEquals(1L, calls("GET,(unmatched),200"));
    }

    @Test
    public void mvcRouteIsOnTheServletSpanAndCountsOneCall() {
        try (Mvc mvc = new Mvc()) {
            Map<String, Object> a = mvc.serve(mvc.route("other", false), mvc.route("echo", true));

            assertEquals("echo", a.get(ID));
            assertEquals(1L, mvc.calls("echo"));
            assertEquals(1L, mvc.calls(""));
        }
    }

    @Test
    public void mvcRouteAskedTwiceForOneRequestCountsOneCall() {
        try (Mvc mvc = new Mvc()) {
            RouterFunction<Object> echo = mvc.route("echo", true);
            Map<String, Object> a = mvc.serve(echo, echo);

            assertEquals("echo", a.get(ID));
            assertEquals(1L, mvc.calls("echo"));
        }
    }

    @Test
    public void mvcRouteThatDoesNotMatchSetsNothing() {
        try (Mvc mvc = new Mvc()) {
            Map<String, Object> a = mvc.serve(mvc.route("echo", false));

            assertFalse(a.containsKey(ID));
            assertEquals(0L, mvc.calls(""));
        }
    }
}
