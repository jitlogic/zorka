package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.modules.HttpExtTestModule;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.server.reactive.ReactorServerHttpRequest;
import org.springframework.http.server.reactive.ReactorServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;
import org.springframework.web.server.adapter.DefaultServerWebExchange;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * The async server section of {@link HttpModule} (WEBFLUX): a request opened without a thread binding with an
 * {@code http} Async Span under its primary key, extra keys, exchange keys through decorators, and the outcome
 * attribute written only by the terminal event that won.
 */
public class HttpAsyncServerUnitTest {

    private static final String T = "0af7651916cd43dd8448eb211c80319c";
    private static final String S = "b7ad6b7169203331";
    private static final CarrierAccess MAP = HttpExtTestModule.MAP_CARRIER;

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture fixture;
    private HttpModule http;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** A decorated exchange, as {@code exchange.mutate()} makes it. */
    static final class Mutated extends ServerWebExchangeDecorator {
        Mutated(ServerWebExchange delegate) {
            super(delegate);
        }
    }

    @Before
    public void setUp() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
    }

    @After
    public void tearDown() throws Exception {
        if (fixture != null) {
            fixture.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules("http")
            .prop("tracer.min.trace.time", "0").prop("tracer.propagation", "w3c");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        http = fixture.module(HttpModule.class);
        fixture.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        });
    }

    /** Runs the processor form with the server fields of a request to {@code uri}; @return the key (the carrier) */
    private Map<String, String> begin(String uri, Map<String, String> headers) {
        Map<String, String> key = headers != null ? headers : new HashMap<String, String>();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);
        rec.put(HttpModule.F_METHOD, "GET");
        rec.put(HttpModule.F_URI, uri);
        rec.put(HttpModule.F_SCHEME, "http");
        rec.put(HttpModule.F_HOST, "localhost");
        rec.put(HttpModule.F_PORT, 8080);
        rec.put(HttpModule.F_PEER, "127.0.0.1");
        rec.put(HttpModule.F_PROTO, "HTTP/1.1");
        rec.put(HttpModule.F_UA, "curl/8");
        assertNotNull(http.serverBeginAsync("KEY", "KEY", MAP).process(rec));
        return key;
    }

    private Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new HashMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(fixture.symbols().symbolName(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    private TraceRecord onlySpan() {
        assertEquals(out.toString(), 1, out.size());
        return out.get(0);
    }

    private long calls(String labels) {
        return ((Number) fixture.zabbix("http.server.calls[" + labels + "]")).longValue();
    }

    private double active() {
        taskScheduler.runCycle("*");
        return (Double) fixture.zabbix("http.server.active_requests.value");
    }

    @Test
    public void asyncBeginIsOneServerAsyncSpanWithTheServerAttributesEndedByEndServer() {
        start();
        Object key = begin("/items/7", null);
        assertTrue(http.serverOpen(key));
        assertFalse("no thread binding", http.serverActive());
        assertEquals(1.0, active(), 0.0);
        assertEquals(0, out.size());

        http.setServerRoute(key, "/items/{id}");
        assertTrue(http.endServer(key, 200, null, "complete"));

        Map<String, Object> a = attrs(onlySpan());
        assertEquals("http", fixture.symbols().symbolName(out.get(0).getMarker().getTraceId()));
        assertEquals("SERVER", a.get("span.kind"));
        assertEquals("GET", a.get("http.request.method"));
        assertEquals("/items/7", a.get("url.path"));
        assertEquals("http", a.get("url.scheme"));
        assertEquals("localhost", a.get("server.address"));
        assertEquals(8080, a.get("server.port"));
        assertEquals("127.0.0.1", a.get("client.address"));
        assertEquals("1.1", a.get("network.protocol.version"));
        assertEquals("curl/8", a.get("user_agent.original"));
        assertEquals("200", a.get("http.response.status_code"));
        assertEquals("/items/{id}", a.get("http.route"));
        assertEquals("complete", a.get(HttpModule.ASYNC_OUTCOME));
        assertEquals(1L, calls("GET,/items/{id},200"));
        assertEquals(0.0, active(), 0.0);
        assertFalse(http.serverOpen(key));
        assertEquals(0, http.registry().size());
    }

    @Test
    public void incomingTraceparentIsTheRemoteParentOfTheAsyncSpan() {
        start();
        Map<String, String> h = new HashMap<String, String>();
        h.put("traceparent", "00-" + T + "-" + S + "-01");
        Object key = begin("/x", h);
        http.endServer(key, 200, null, "complete");

        TraceRecord span = onlySpan();
        assertEquals(T, span.getMarker().getDstate().getTraceIdHex());
        assertEquals(S, span.getMarker().getDstate().getParentIdHex());
    }

    @Test
    public void directFormTreatsTheKeyAsCarrierAndSetsNoFields() {
        start();
        Map<String, String> h = new HashMap<String, String>();
        h.put("traceparent", "00-" + T + "-" + S + "-01");
        assertTrue(http.serverBeginAsync(h, MAP));
        assertFalse("second begin under the same key", http.serverBeginAsync(h, MAP));
        http.setServerAttr(h, "app.k", "v");
        http.endServer(h, 204, null, null);

        TraceRecord span = onlySpan();
        Map<String, Object> a = attrs(span);
        assertEquals(T, span.getMarker().getDstate().getTraceIdHex());
        assertEquals("v", a.get("app.k"));
        assertEquals("204", a.get("http.response.status_code"));
        assertNull(a.get("url.path"));
        assertNull(a.get(HttpModule.ASYNC_OUTCOME));
        assertEquals(1L, calls(""));
    }

    @Test
    public void extraKeyAndExchangeDecoratorsReachTheRequestFromAnotherThread() throws Exception {
        start();
        final Object ops = begin("/e", null);
        final DefaultServerWebExchange exchange = new DefaultServerWebExchange(
            new ReactorServerHttpRequest(ops, "/e"), new ReactorServerHttpResponse(ops));
        http.serverKey(ops, exchange);
        final ServerWebExchange mutated = new Mutated(new Mutated(exchange));

        assertSame(exchange, http.webExchange(exchange));
        assertSame(exchange, http.webExchange(mutated));
        assertSame(exchange, http.webExchange(new Mutated(exchange)));
        assertNull(http.webExchange(null));

        Thread t = new Thread(() -> http.setServerAttr(http.webExchange(mutated), "app.m", "m"));
        t.start();
        t.join();
        http.endServer(exchange, 200, null, "complete");

        assertEquals("m", attrs(onlySpan()).get("app.m"));
        assertEquals(0, http.registry().size());
    }

    @Test
    public void unregisteredExchangeFallsBackToItsNativeRequest() {
        start();
        Object nat = new Object();
        ServerWebExchange exchange = new DefaultServerWebExchange(new ReactorServerHttpRequest(nat, "/n"),
            new ReactorServerHttpResponse(nat));

        assertSame(nat, http.webExchange(new Mutated(exchange)));
        Object plain = new Object();
        assertSame("not an exchange: itself", plain, http.webExchange(plain));
    }

    @Test
    public void completionRacingCancelEndsOnceAndTheWinnerWritesTheOutcome() throws Exception {
        start();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final CyclicBarrier barrier = new CyclicBarrier(2);
            for (int i = 0; i < 1000; i++) {
                out.clear();
                final Object key = begin("/race", null);
                Future<Boolean> done = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return http.endServer(key, 200, null, "complete");
                });
                Future<Boolean> cancel = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return http.endServer(key, null, null, "abort");
                });
                boolean d = done.get(10, TimeUnit.SECONDS), c = cancel.get(10, TimeUnit.SECONDS);
                assertTrue("exactly one terminal event in round " + i, d ^ c);
                Map<String, Object> a = attrs(onlySpan());
                assertEquals("round " + i, d ? "complete" : "abort", a.get(HttpModule.ASYNC_OUTCOME));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1000L, calls(""));
        assertEquals(0.0, active(), 0.0);
        assertEquals(0, http.registry().size());
    }

    @Test
    public void anExpiredRequestLeavesTheActiveRequestsWithoutAMetric() throws Exception {
        start("tracer.async.timeout", "1");
        Object key = begin("/slow", null);
        Thread.sleep(20);

        assertEquals(0.0, active(), 0.0);
        assertFalse(http.endServer(key, 200, null, "complete"));
        assertEquals(0L, calls(""));
    }

    @Test
    public void aRequestRefusedByAFullRegistryIsOneAsyncOverflow() {
        start("tracer.async.max", "1");
        Map<String, String> a = begin("/a", null);
        long before = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        assertFalse(http.serverBeginAsync(a, MAP));
        assertEquals("a repeated begin loses nothing", before,
            AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));

        Map<String, String> b = begin("/b", null);
        assertEquals("the refused request", before + 1, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
        assertFalse(http.serverOpen(b));
        assertEquals(1L, http.activeRequests());

        http.serverKey(a, new Object());
        assertEquals("a refused further key loses nothing", before + 1,
            AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
    }

    @Test
    public void excludedUriOpensNothing() {
        start();
        Map<String, String> key = begin("/favicon.ico", null);

        assertFalse(http.serverOpen(key));
        assertFalse(http.endServer(key, 200, null, "complete"));
        assertEquals(0.0, active(), 0.0);
        assertEquals(0, out.size());
    }

    @Test
    public void withoutHttpTraceTheRequestIsCountedButHasNoSpan() {
        start("http.trace", "no");
        Object key = begin("/n", null);
        assertTrue(http.endServer(key, 500, null, "complete"));

        assertEquals(0, out.size());
        assertEquals(1L, calls("GET,(unmatched),500"));
    }

    @Test
    public void withoutHttpStatsTheRequestHasASpanAndNoActiveCount() {
        start("http.stats", "no");
        Object key = begin("/n", null);
        assertTrue(http.endServer(key, 200, null, "complete"));

        assertEquals(1, out.size());
        assertFalse(http.serverOpen(key));
    }
}
