package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * The one-terminal-event guard of async server requests: concurrent {@code endServer}, the dispatch's
 * {@code serverEnd} after {@code serverAsync}, the flush to the key's Async Span, expiry.
 */
public class HttpTerminalGuardUnitTest {

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture fixture;
    private HttpModule http;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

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
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("http")
            .prop("tracer.min.trace.time", "0");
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

    private static Map<String, Object> rec() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest("/async", "GET", null));
        rec.put("RESP", new FakeServletResponse(200));
        return rec;
    }

    /** A dispatch that makes its request pending under {@code key}, then returns. */
    private void asyncDispatch(Object key) {
        Map<String, Object> r = fixture.run("SERVLET_HTTP", rec(), SpyLib.ON_ENTER);
        http.serverAsync(key);
        fixture.run("SERVLET_HTTP", r, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    private long calls() {
        return (Long) fixture.zabbix("http.server.calls[]");
    }

    private double active() {
        taskScheduler.runCycle("*");
        return (Double) fixture.zabbix("http.server.active_requests.value");
    }

    @Test
    public void concurrentEndServerEndsEachRequestOnce() throws Exception {
        start();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final CyclicBarrier barrier = new CyclicBarrier(2);
            for (int i = 0; i < 1000; i++) {
                final Object key = new Object();
                asyncDispatch(key);
                assertTrue(http.serverOpen(key));
                Callable<Boolean> end = () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return http.endServer(key, 200, null);
                };
                Future<Boolean> a = pool.submit(end), b = pool.submit(end);
                boolean ra = a.get(10, TimeUnit.SECONDS), rb = b.get(10, TimeUnit.SECONDS);
                assertTrue("exactly one true in round " + i, ra ^ rb);
                assertFalse(http.serverOpen(key));
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1000L, calls());
        assertEquals(0.0, active(), 0.0);
        assertEquals(0, http.registry().size());
    }

    @Test
    public void endServerRacingTheDispatchEndFlushesOnce() throws Exception {
        start();
        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            for (int i = 0; i < 1000; i++) {
                final Object key = new Object();
                Map<String, Object> r = fixture.run("SERVLET_HTTP", rec(), SpyLib.ON_ENTER);
                http.serverAsync(key);
                Future<Boolean> f = pool.submit(() -> http.endServer(key, 201, null));
                fixture.run("SERVLET_HTTP", r, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
                assertTrue(f.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1000L, calls());
        assertEquals(1000L, fixture.zabbix("http.server.calls[GET,(unmatched),201]"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void dispatchEndOfAPendingRequestIsNoTerminalEvent() {
        start();
        Object key = new Object();
        asyncDispatch(key);

        assertEquals(0L, calls());
        assertTrue(http.serverOpen(key));
        assertEquals(1.0, active(), 0.0);

        assertTrue(http.endServer(key, 200, null));
        assertFalse(http.endServer(key, 200, null));
        assertEquals(1L, calls());
        assertFalse(http.serverOpen(key));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void boundThreadAttributeReachesTheKeysAsyncSpanAtTheFlush() throws Exception {
        start();
        final Object key = new Object();
        asyncDispatch(key);
        fixture.agent().getTracerLib().asyncSpanBegin("http", key);
        out.clear();

        Thread t = new Thread(() -> {
            http.bindServer(key);
            http.setServerAttr("app.late", "v");
            http.setServerRoute("/r/{id}");
            http.unbindServer();
        });
        t.start();
        t.join();
        assertTrue(http.endServer(key, 404, null));

        assertEquals(out.toString(), 1, out.size());
        TraceRecord span = out.get(0);
        assertEquals("v", span.getAttr(fixture.symbols().symbolId("app.late")));
        assertEquals("/r/{id}", span.getAttr(fixture.symbols().symbolId("http.route")));
        assertEquals("404", span.getAttr(fixture.symbols().symbolId("http.response.status_code")));
        assertEquals(1L, fixture.zabbix("http.server.calls[GET,/r/{id},404]"));
    }

    @Test
    public void attributesSetAfterTheFlushAreDropped() {
        start();
        Object key = new Object();
        asyncDispatch(key);
        fixture.agent().getTracerLib().asyncSpanBegin("http", key);
        out.clear();
        http.setServerAttr(key, "app.early", "v");
        assertTrue(http.endServer(key, 200, null));

        http.setServerAttr(key, "app.late", "v");
        http.bindServer(key);
        assertFalse("an ended request binds nothing", http.serverActive());
        http.setServerAttr("app.late", "v");

        assertEquals(out.toString(), 1, out.size());
        TraceRecord span = out.get(0);
        assertEquals("v", span.getAttr(fixture.symbols().symbolId("app.early")));
        assertNull(span.getAttr(fixture.symbols().symbolId("app.late")));
    }

    @Test
    public void expiredAsyncRequestLeavesTheActiveRequestsWithoutAMetric() throws Exception {
        start("tracer.async.timeout", "1");
        Object key = new Object();
        asyncDispatch(key);
        Thread.sleep(20);

        assertEquals(0.0, active(), 0.0);
        assertEquals(0L, calls());
        assertFalse(http.endServer(key, 200, null));
        assertEquals(0, http.registry().size());
    }

    @Test
    public void fullRegistryLeavesTheRequestSync() {
        start("tracer.async.max", "1");
        Object k1 = new Object(), k2 = new Object();
        asyncDispatch(k1);
        asyncDispatch(k2);

        assertEquals("the second one ended with its dispatch", 1L, calls());
        assertTrue(http.endServer(k1, 200, null));
        assertEquals(2L, calls());
        assertEquals(0.0, active(), 0.0);
    }

    // servlet async (SERVLET-SERVERS)

    private static Map<String, Object> keyRec(Object key, Object... kv) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);
        for (int i = 0; i < kv.length; i += 2) {
            rec.put((String) kv[i], kv[i + 1]);
        }
        return rec;
    }

    private String outcomeOf(Object key, Runnable markers, Object terminalError) {
        asyncDispatch(key);
        fixture.agent().getTracerLib().asyncSpanBegin("http", key);
        out.clear();
        markers.run();
        http.serverAsyncEnd("KEY", "ST", "ERR").process(keyRec(key, "ST", 500, "ERR", terminalError));
        assertEquals(out.toString(), 1, out.size());
        return (String) out.get(0).getAttr(fixture.symbols().symbolId(HttpModule.ASYNC_OUTCOME));
    }

    @Test
    public void asyncOutcomePrecedence() {
        start();
        final Object k1 = new Object(), k2 = new Object(), k3 = new Object(), k4 = new Object();
        assertEquals("timeout", outcomeOf(k1, () -> {
            http.serverAsyncError("KEY", "E").process(keyRec(k1, "E", new java.io.IOException("x")));
            http.serverAsyncTimeout("KEY").process(keyRec(k1));
        }, null));
        out.clear();
        assertEquals("abort", outcomeOf(k2, () ->
            http.serverAsyncError("KEY", "E").process(keyRec(k2, "E", new java.io.IOException("x"))), null));
        out.clear();
        assertEquals("first error kept", "error", outcomeOf(k3, () -> {
            http.serverAsyncError("KEY", "E").process(keyRec(k3, "E", new IllegalStateException("x")));
            http.serverAsyncError("KEY", "E").process(keyRec(k3, "E", new java.io.IOException("x")));
        }, null));
        out.clear();
        assertEquals("complete", outcomeOf(k4, () -> { }, null));
        assertEquals(4L, fixture.zabbix("http.server.calls[GET,(unmatched),500]"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void terminalHookOnAKeyWithoutAnOpenRequestDoesNothing() {
        start();
        Map<String, Object> rec = keyRec(new Object(), "ST", 200);
        assertSame(rec, http.serverAsyncEnd("KEY", "ST", null).process(rec));
        assertSame(rec, http.serverAsyncTimeout("KEY").process(rec));
        assertSame(rec, http.serverAsyncError("KEY", "ST").process(rec));
        assertSame(rec, http.serverDispatch("KEY", null, true).process(rec));
        assertNull(rec.get(HttpModule.F_REDISPATCH));
        assertEquals(0L, calls());
    }

    @Test
    public void redispatchBindsTheThreadAndBeginsNoSecondRequest() {
        start();
        Object key = new Object();
        asyncDispatch(key);

        Map<String, Object> rec = rec();
        rec.put("KEY", key);
        http.serverDispatch("KEY", r -> true, false).process(rec);
        assertNotNull(rec.get(HttpModule.F_REDISPATCH));
        assertTrue(http.serverActive());
        http.setServerAttr("app.redispatch", "v");
        assertSame("serverBegin begins nothing", rec, http.serverBegin(null, null).process(rec));
        assertNull(rec.get(HttpModule.F_SERVER_STATE));
        assertNull("serverEnd drops the rest of the chain", http.serverEnd().process(rec));
        assertFalse("unbound", http.serverActive());
        assertEquals(0L, calls());
        assertEquals(1.0, active(), 0.0);
        assertTrue(http.endServer(key, 200, null));
        assertEquals(1L, calls());
    }

    @Test
    public void dispatchOnAStaleKeyEndsTheStaleRequestWithOther() {
        start();
        Object key = new Object();
        asyncDispatch(key);
        fixture.agent().getTracerLib().asyncSpanBegin("http", key);
        out.clear();

        Map<String, Object> rec = keyRec(key);
        http.serverDispatch("KEY", r -> false, true).process(rec);
        assertNull(rec.get(HttpModule.F_REDISPATCH));
        assertFalse(http.serverOpen(key));
        assertEquals(1L, fixture.zabbix("http.server.calls[GET,(unmatched),]"));
        assertEquals(out.toString(), 1, out.size());
        assertEquals("_OTHER", out.get(0).getAttr(fixture.symbols().symbolId("error.type")));
        assertEquals("error", out.get(0).getAttr(fixture.symbols().symbolId(HttpModule.ASYNC_OUTCOME)));
    }

    @Test
    public void throwingAsyncProbeCountsAsFalse() {
        start();
        Map<String, Object> r = fixture.run("SERVLET_HTTP", rec(), SpyLib.ON_ENTER);
        r.put("KEY", new Object());
        http.serverReturn("KEY", x -> {
            throw new IllegalStateException("probe");
        }).process(r);
        fixture.run("SERVLET_HTTP", r, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        assertEquals("ended with its dispatch", 1L, calls());
    }
}
