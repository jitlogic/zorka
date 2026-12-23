package com.jitlogic.zorka.instrument.libs.webflux;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.http.HttpModule;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * Server Probes of {@code libs/webflux} on real instrumented calls through the fakes: one {@code http} server Async
 * Span per Reactor Netty request, route and handler, errors, and exactly one terminal event (criterion 2).
 */
public class WebFluxServerUnitTest extends WebFluxTestBase {

    private static final String OUTCOME = HttpModule.ASYNC_OUTCOME;

    @Test
    public void annotatedRequestIsOneServerAsyncSpanWithRouteHandlerAndNoQuery() {
        start();
        Map<String, Object> r = serve("uri", "/webflux/items/7?secret=1", "route", "/webflux/items/{id}",
            "action", "ok", "headers", Collections.singletonMap("User-Agent", "curl/8"));

        assertEquals("item:7", r.get("body"));
        TraceRecord span = onlyServerSpan();
        Map<String, Object> a = attrs(span);
        assertEquals("http", name(span.getMarker().getTraceId()));
        assertEquals("GET", a.get("http.request.method"));
        assertEquals("/webflux/items/7", a.get("url.path"));
        assertEquals("http", a.get("url.scheme"));
        assertEquals("localhost", a.get("server.address"));
        assertEquals(8080, a.get("server.port"));
        assertEquals("127.0.0.1", a.get("client.address"));
        assertEquals("1.1", a.get("network.protocol.version"));
        assertEquals("curl/8", a.get("user_agent.original"));
        assertEquals("200", a.get("http.response.status_code"));
        assertEquals("/webflux/items/{id}", a.get("http.route"));
        assertEquals("com.example.webflux.ItemsController.item", a.get("code.function.name"));
        assertEquals("complete", a.get(OUTCOME));
        assertNull(a.get("error.type"));
        for (Object v : a.values()) {
            assertFalse(a.toString(), String.valueOf(v).contains("secret"));
        }
        assertEquals(1L, calls("GET,/webflux/items/{id},200"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void incomingTraceparentContinuesTheTrace() {
        start();
        serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "ok",
            "headers", Collections.singletonMap("traceparent", "00-" + T + "-" + S + "-01"));

        TraceRecord span = onlyServerSpan();
        assertEquals(T, ctx(span).getTraceIdHex());
        assertEquals(S, ctx(span).getParentIdHex());
    }

    @Test
    public void functionalRouteHasTheRouteAndNoHandlerMethod() {
        start();
        serve("uri", "/webflux/fn/items/3", "route", "/webflux/fn/items/{id}", "functional", true, "action", "ok");

        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("/webflux/fn/items/{id}", a.get("http.route"));
        assertNull(a.get("code.function.name"));
        assertEquals(1L, calls("GET,/webflux/fn/items/{id},200"));
    }

    @Test
    public void unmatchedPathHasNoRouteAttributeAndTheUnmatchedLabelAndNoError() {
        start();
        Map<String, Object> r = serve("uri", "/nowhere", "action", "ok");

        assertEquals(404, r.get("status"));
        Map<String, Object> a = attrs(onlyServerSpan());
        assertNull(a.get("http.route"));
        assertNull(a.get("error.type"));
        assertEquals("404", a.get("http.response.status_code"));
        assertEquals(1L, calls("GET,(unmatched),404"));
    }

    @Test
    public void unhandledErrorResolvedByBootsHandlerIs500WithTheExceptionClass() {
        start();
        Map<String, Object> r = serve("uri", "/webflux/fail", "route", "/webflux/{x}", "action", "fail");

        assertEquals(500, r.get("status"));
        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("java.lang.IllegalStateException", a.get("error.type"));
        assertEquals("boom", a.get("exception.message"));
        assertEquals("500", a.get("http.response.status_code"));
        assertEquals("complete", a.get(OUTCOME));
    }

    @Test
    public void handledStatusesBelow500CarryNoError() {
        start();
        serve("uri", "/webflux/status/418", "route", "/webflux/status/{code}", "action", "status:418");

        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("418", a.get("http.response.status_code"));
        assertNull(a.get("error.type"));
        assertEquals(1L, calls("GET,/webflux/status/{code},418"));
    }

    @Test
    public void exceptionWithoutStatusCodeAnswered404CarriesNoError() {
        start();
        Map<String, Object> r = serve("uri", "/webflux/missing", "route", "/webflux/{x}", "action", "notFound");

        assertEquals(404, r.get("status"));
        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("404", a.get("http.response.status_code"));
        assertNull(a.get("error.type"));
        assertEquals(1L, calls("GET,/webflux/{x},404"));
    }

    @Test
    public void exceptionWithStatusCode404Answered500IsTheError() {
        start();
        Map<String, Object> r = serve("uri", "/webflux/remote", "route", "/webflux/{x}", "action", "downstream:404");

        assertEquals(500, r.get("status"));
        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("500", a.get("http.response.status_code"));
        assertEquals("com.example.webflux.DownstreamException", a.get("error.type"));
    }

    @Test
    public void unresolvedErrorOnBothFrameworkFormsIsTheError() {
        for (boolean observation : new boolean[]{false, true}) {
            start();
            serve("uri", "/webflux/fail", "route", "/webflux/{x}", "action", "fail", "handlers", "none",
                "observation", observation);
            assertEquals("observation=" + observation, "java.lang.IllegalStateException",
                attrs(onlyServerSpan()).get("error.type"));
            f.close();
            f = null;
            out.clear();
        }
    }

    @Test
    public void handlerErrorBeforeHeadersOnAnActiveChannelEndsWithErrorAnd500() {
        start();
        serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "ok", "end", "error");

        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("error", a.get(OUTCOME));
        assertEquals("java.lang.IllegalStateException", a.get("error.type"));
        assertEquals("500", a.get("http.response.status_code"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void handlerErrorBeforeHeadersOnAClosedChannelEndsWithErrorAndNoStatus() {
        start();
        serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "ok", "end", "errorInactive");

        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("error", a.get(OUTCOME));
        assertEquals("java.lang.IllegalStateException", a.get("error.type"));
        assertNull(a.get("http.response.status_code"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void outboundErrorAfterHeadersEndsWithErrorAndTheSentStatus() {
        start();
        serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "ok", "end", "outboundError");

        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("error", a.get(OUTCOME));
        assertEquals("java.io.IOException", a.get("error.type"));
        assertEquals("200", a.get("http.response.status_code"));
    }

    @Test
    public void everyCancelOrCloseCallbackIsAnAbort() {
        for (String end : new String[]{"close", "dispose", "terminate", "terminateInternal"}) {
            start();
            serve("uri", "/webflux/slow", "route", "/webflux/{x}", "action", "ok", "end", end);
            Map<String, Object> a = attrs(onlyServerSpan());
            assertEquals(end, "abort", a.get(OUTCOME));
            assertNull(end, a.get("http.response.status_code"));
            assertEquals(end, 1L, calls(""));
            assertEquals(end, 0.0, active(), 0.0);
            f.close();
            f = null;
            out.clear();
        }
    }

    @Test
    public void laterTerminalCallbacksChangeNothing() {
        start();
        Map<String, Object> r = serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "ok");
        Object ops = r.get("ops");
        for (String end : new String[]{"close", "dispose", "terminate", "error", "complete"}) {
            call("end", ops, null, end);
        }

        assertEquals("complete", attrs(onlyServerSpan()).get(OUTCOME));
        assertEquals(1L, calls(""));
    }

    @Test
    public void completionRacingCancelOnTwoThreadsEndsOnce() throws Exception {
        start();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final CyclicBarrier barrier = new CyclicBarrier(2);
            for (int i = 0; i < 1000; i++) {
                out.clear();
                final Object ops = serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "ok",
                    "end", "none").get("ops");
                Future<?> done = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    call("end", ops, null, "complete");
                    return null;
                });
                Future<?> cancel = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    call("end", ops, null, "dispose");
                    return null;
                });
                done.get(10, TimeUnit.SECONDS);
                cancel.get(10, TimeUnit.SECONDS);
                Object outcome = attrs(onlyServerSpan()).get(OUTCOME);
                assertTrue("round " + i + ": " + outcome, "complete".equals(outcome) || "abort".equals(outcome));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1000L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void webSocketReplacementByTheCopyConstructorBeginsNothing() {
        start();
        Map<String, Object> r = serve("uri", "/ws", "route", "/{x}", "action", "ok", "end", "none");
        out.clear();
        Object ws = app.call("reactor.netty.http.server.HttpServerOperations", "upgrade", r.get("ops"));
        call("end", r.get("ops"), null, "complete");
        call("end", ws, null, "complete");

        assertEquals(1, serverSpans().size());
        assertEquals(1L, calls(""));
    }

    @Test
    public void argumentsAndReturnValuesAreTheSameWithAndWithoutTheModule() {
        Map<String, Object> with;
        Map<String, Object> without;
        start();
        with = serve("uri", "/webflux/items/9", "route", "/webflux/items/{id}", "action", "ok");
        f.close();
        f = null;
        out.clear(); // their symbol ids are of the closed agent's registry
        startWith(new String[]{"http"});
        without = serve("uri", "/webflux/items/9", "route", "/webflux/items/{id}", "action", "ok");

        assertEquals(without.get("body"), with.get("body"));
        assertEquals(without.get("status"), with.get("status"));
        assertSame(with.get("ops"), nativeRequest(with.get("exchange")));
        assertSame(without.get("ops"), nativeRequest(without.get("exchange")));
        assertTrue(serverSpans().isEmpty());
    }

    private static Object nativeRequest(Object exchange) {
        try {
            Object req = exchange.getClass().getMethod("getRequest").invoke(exchange);
            return req.getClass().getMethod("getNativeRequest").invoke(req);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void springsHandlerMethodIsNamedByBeanClassAndMethod() {
        start();
        for (int i = 0; i < 2; i++) {
            out.clear();
            serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "springHandler", true);
            Map<String, Object> a = attrs(onlyServerSpan());
            assertEquals("com.example.webflux.ItemsController.item", a.get("code.function.name"));
            assertEquals("/webflux/items/{id}", a.get("http.route"));
        }
    }

    @Test
    public void aGetterOfTheOperationsThatThrowsLeavesOnlyItsAttributesUnset() {
        String[][] getters = {{"method", "http.request.method"}, {"uri", "url.path"}, {"scheme", "url.scheme"},
            {"hostName", "server.address"}, {"hostPort", "server.port"}, {"remoteAddress", "client.address"},
            {"protocol", "network.protocol.version"}, {"requestHeaders", "user_agent.original"}};
        start();
        java.util.Map<String, String> headers = java.util.Collections.singletonMap("User-Agent", "ua/1");
        serve("uri", "/x/1?q", "route", "/x/{id}", "action", "ok", "headers", headers);
        Map<String, Object> healthy = attrs(onlyServerSpan());
        for (String[] g : getters) {
            out.clear();
            serve("uri", "/x/1?q", "route", "/x/{id}", "action", "ok", "headers", headers, "broken", g[0]);
            assertTrue(g[0], healthy.containsKey(g[1]));
            Map<String, Object> expected = new java.util.LinkedHashMap<String, Object>(healthy);
            expected.remove(g[1]);
            assertEquals(g[0], expected, attrs(onlyServerSpan()));
        }
    }

    @Test
    public void aStatusThatCannotBeReadIsMissing() {
        start();
        serve("uri", "/x/1", "route", "/x/{id}", "action", "ok", "brokenEnd", "status");
        Map<String, Object> a = attrs(onlyServerSpan());
        assertFalse(a.containsKey("http.response.status_code"));
        assertEquals("complete", a.get(HttpModule.ASYNC_OUTCOME));
        assertEquals(1L, calls(""));
    }
}
