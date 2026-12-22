package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.HookResponse;
import com.jitlogic.zorka.instrument.test.modules.HttpExtTestModule;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import java.lang.ref.Reference;
import java.lang.reflect.Field;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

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
 * Stream state of {@link HttpModule} (STREAMING): a stream attached to a request at its thread or by key, counted
 * through its stream key, and ended by the request's one terminal event, which writes the stream attributes and
 * records {@code http.server.stream.duration} instead of {@code http.server.request.duration}.
 */
public class HttpStreamUnitTest {

    private InstrumentFixture fixture;
    private HttpModule http;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;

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

    /** A scrape of the gauge, which sweeps the registries first. */
    private double active() {
        taskScheduler.runCycle("*");
        return (Double) fixture.zabbix("http.server.active_requests.value");
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("http")
            .prop("tracer.min.trace.time", "0").prop("http.error.codes", "503");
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

    /** One servlet dispatch; the hook runs on the request thread while the request is open; its failure is thrown. */
    private Map<String, Object> call(String uri, int status, Runnable hook) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest(uri, "GET", null));
        final Throwable[] failure = new Throwable[1];
        rec.put("RESP", new HookResponse(status, hook == null ? null : () -> {
            try {
                hook.run();
            } catch (RuntimeException | Error e) {
                failure[0] = e;
            }
        }));
        Map<String, Object> ret = fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN,
            SpyLib.ON_SUBMIT);
        if (failure[0] != null) {
            // a processor would swallow it
            throw new AssertionError("hook of " + uri + ": " + failure[0], failure[0]);
        }
        return ret;
    }

    /** Opens an async request under a new key (the WebFlux form). */
    private Object begin() {
        Map<String, String> key = new HashMap<String, String>();
        assertTrue(http.serverBeginAsync(key, HttpExtTestModule.MAP_CARRIER));
        return key;
    }

    private static Map<String, Object> hints() {
        Map<String, Object> h = new HashMap<String, Object>();
        h.put("logPrefix", "[1] ");
        return h;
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

    private Map<String, Object> onlySpan() {
        assertEquals(out.toString(), 1, out.size());
        return attrs(out.get(0));
    }

    private long count(String query) {
        return ((Number) fixture.zabbix(query)).longValue();
    }

    @Test
    public void streamAttachedOnTheRequestThreadEndsWithTheDispatchInTheStreamMetricOnly() {
        start();
        final Object emitter = new Object();
        call("/s", 200, () -> {
            HttpStream s = http.serverStream(emitter);
            assertNotNull(s);
            http.setServerRoute("/s");
            http.stream(emitter).event(5);
            http.stream(emitter).event(3);
        });

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals(Boolean.TRUE, a.get("http.response.streaming"));
        assertEquals(2L, a.get("http.response.stream.events"));
        assertEquals(8L, a.get("http.response.stream.size"));
        assertEquals("complete", a.get("http.response.stream.close"));
        assertEquals(1L, count("http.server.stream.calls[GET,/s,complete]"));
        assertEquals(0L, count("http.server.calls[]"));
        assertNull("the stream key is removed at the terminal event", http.stream(emitter));
        assertEquals(0L, http.activeRequests());
    }

    @Test
    public void requestWithoutStreamStaysInTheRequestMetric() {
        start();
        call("/plain", 200, null);

        assertNull(fixture.traceAttrs().get("http.response.streaming"));
        assertEquals(1L, count("http.server.calls[GET,(unmatched),200]"));
        assertEquals(0L, count("http.server.stream.calls[]"));
    }

    @Test
    public void streamingAttributeIsSetAtAttach() {
        start();
        Object key = begin();
        Map<String, Object> h = hints();
        assertNotNull(http.serverStream(key, h, true));
        assertSame("a second attach reuses the state", http.stream(h), http.serverStream(key, new Object(), false));
        assertTrue(http.stream(h).sse());
        http.endServer(key, 200, null, "complete");

        Map<String, Object> a = onlySpan();
        assertEquals(Boolean.TRUE, a.get("http.response.streaming"));
        assertEquals(0L, a.get("http.response.stream.events"));
        assertEquals("complete", a.get("http.response.stream.close"));
    }

    @Test
    public void keyedAttachNeedsAnOpenServerRequest() {
        start();
        assertNull("no request under the key", http.serverStream(new Object(), hints(), true));
        assertNull("no request on the thread", http.serverStream(new Object()));
        Object key = begin();
        http.endServer(key, 200, null, "complete");
        assertNull("ended", http.serverStream(key, hints(), true));
        assertNull(http.stream(null));
    }

    private String closeOf(String outcome, Object error, boolean sendFailed) {
        out.clear();
        Object key = begin();
        Map<String, Object> h = hints();
        HttpStream s = http.serverStream(key, h, false);
        s.event(1);
        if (sendFailed) {
            s.sendFailed();
        }
        assertTrue(http.endServer(key, error != null ? 500 : 200, error, outcome));
        return (String) onlySpan().get("http.response.stream.close");
    }

    @Test
    public void closeReasonFollowsTheOutcome() {
        start();
        assertEquals("complete", closeOf("complete", null, false));
        assertEquals("disconnect", closeOf("complete", null, true));
        assertEquals("timeout", closeOf("timeout", "timeout", false));
        assertEquals("disconnect", closeOf("abort", null, false));
        assertEquals("error", closeOf("error", new IllegalStateException("x"), false));
        assertEquals("complete", closeOf(null, null, false));
        assertEquals("disconnect", closeOf(null, null, true));
        assertEquals("error", closeOf(null, new IllegalStateException("x"), false));

        assertEquals(2L, count("http.server.stream.calls[,,complete]"));
        assertEquals(3L, count("http.server.stream.calls[,,disconnect]"));
        assertEquals(1L, count("http.server.stream.calls[,,timeout]"));
        assertEquals(2L, count("http.server.stream.calls[,,error]"));
        assertEquals(2L, count("http.server.stream.errors[,,error]"));
        assertEquals(0L, count("http.server.calls[]"));
    }

    @Test
    public void servletAsyncOutcomeAttributeGivesTheCloseReason() {
        start();
        final Object asyncKey = new Object();
        final Object emitter = new Object();
        call("/a", 200, () -> {
            http.serverAsync(asyncKey);
            http.serverStream(emitter).event(7);
        });
        assertEquals(0L, count("http.server.stream.calls[]"));
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("K", asyncKey);
        rec.put("ST", 200);
        rec.put("ERR", new java.io.IOException("Broken pipe"));
        http.serverAsyncEnd("K", "ST", "ERR").process(rec);

        assertEquals(1L, count("http.server.stream.calls[,,disconnect]"));
        assertEquals(0L, count("http.server.calls[]"));
        assertEquals(0L, http.activeRequests());
    }

    @Test
    public void failedSendEndsTheAsyncRequestOnceWithOutcomeAbort() {
        start();
        final Object asyncKey = new Object();
        final Object emitter = new Object();
        final HttpStream[] s = new HttpStream[1];
        call("/a", 200, () -> {
            http.serverAsync(asyncKey);
            s[0] = http.serverStream(emitter);
            s[0].event(7);
        });
        assertEquals(1L, http.activeRequests());
        fixture.agent().getTracerLib().asyncSpanBegin("http", asyncKey);
        out.clear();

        assertTrue(http.streamFailed(s[0], new java.io.IOException("Broken pipe")));
        assertFalse("ended already", http.streamFailed(s[0], new java.io.IOException("again")));
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("K", asyncKey);
        rec.put("ST", 200);
        rec.put("ERR", new IllegalStateException("later"));
        http.serverAsyncEnd("K", "ST", "ERR").process(rec);

        Map<String, Object> a = onlySpan();
        assertEquals("abort", a.get("zorka.http.async.outcome"));
        assertEquals("disconnect", a.get("http.response.stream.close"));
        assertEquals("java.io.IOException", a.get("error.type"));
        assertEquals(1L, count("http.server.stream.calls[,,disconnect]"));
        assertEquals(1L, count("http.server.stream.calls[]"));
        assertEquals(0L, http.activeRequests());
    }

    @Test
    public void failedSendOfASyncRequestEndsNothingOfItsOwn() {
        start();
        final Object emitter = new Object();
        final boolean[] ended = new boolean[1];
        call("/s", 200, () -> {
            HttpStream s = http.serverStream(emitter);
            ended[0] = http.streamFailed(s, new java.io.IOException("Broken pipe"));
            s.sendFailed();
        });

        assertFalse(ended[0]);
        assertFalse(http.streamFailed(null, new java.io.IOException()));
        assertFalse(http.streamFailed(http.earlyStream(new Object()), new java.io.IOException()));
        assertEquals("disconnect", onlySpan().get("http.response.stream.close"));
        assertEquals(1L, count("http.server.stream.calls[]"));
    }

    @Test
    public void earlyStreamIsAttachedLater() {
        start();
        final Object emitter = new Object();
        HttpStream early = http.earlyStream(emitter);
        early.event(4);
        assertSame(early, http.earlyStream(emitter));
        call("/e", 200, () -> assertSame(early, http.serverStream(emitter)));

        assertEquals(1L, fixture.traceAttrs().get("http.response.stream.events"));
        assertEquals(4L, fixture.traceAttrs().get("http.response.stream.size"));
    }

    /**
     * MVC 6.2+: a feeder's send can run while {@code initialize} attaches (the handler is set later, under the lock):
     * it finds no state, makes an early one; the attach must end up with that same one, not a second state the
     * send's count never reaches.
     */
    @Test
    public void sendRacingWithTheAttachCountsIntoTheAttachedState() throws Exception {
        start();
        ExecutorService pool = Executors.newFixedThreadPool(1);
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final List<String> lost = Collections.synchronizedList(new ArrayList<String>());
        try {
            for (int i = 0; i < 500; i++) {
                final int round = i;
                final Object emitter = new Object();
                call("/race", 200, () -> {
                    Future<?> feeder = pool.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        HttpStream s = http.stream(emitter);
                        (s != null ? s : http.earlyStream(emitter)).event(1);
                        return null;
                    });
                    try {
                        barrier.await(5, TimeUnit.SECONDS);
                        HttpStream attached = http.serverStream(emitter);
                        feeder.get(5, TimeUnit.SECONDS);
                        if (attached.events() != 1 || http.stream(emitter) != attached) {
                            lost.add("round " + round + ": events " + attached.events());
                        }
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(Collections.emptyList(), lost);
    }

    @Test
    public void emptyHintsAreNeverAKey() {
        start();
        Object key = begin();
        Map<String, Object> empty = Collections.emptyMap();
        HttpStream s = http.serverStream(key, empty, true);
        assertNotNull(s);
        assertNull(http.stream(empty));
        assertNull(http.stream(new HashMap<String, Object>()));
        http.endServer(key, 200, null, "complete");
        assertEquals(Boolean.TRUE, onlySpan().get("http.response.streaming"));
    }

    @Test
    public void streamAliasMapsAnotherKeyToTheSameState() {
        start();
        Object key = begin();
        Map<String, Object> h = hints();
        HttpStream s = http.serverStream(key, h, false);
        Map<String, Object> merged = new HashMap<String, Object>(h);
        merged.put("ctx", "x");

        http.streamAlias(h, merged);
        assertSame(s, http.stream(merged));

        Map<String, Object> other = hints();
        Map<String, Object> otherMerged = new HashMap<String, Object>(other);
        http.streamAlias(other, otherMerged);
        assertNull("unknown old key", http.stream(otherMerged));

        http.streamAlias(h, h);
        http.streamAlias(h, Collections.<String, Object>emptyMap());
        http.streamAlias(h, null);
        http.streamAlias(null, new HashMap<String, Object>(h));
        assertNull(http.stream(Collections.<String, Object>emptyMap()));
        assertEquals("one state, two keys", 2, http.streams().size());

        http.endServer(key, 200, null, "complete");
        assertNull(http.stream(merged));
        assertEquals(0, http.streams().size());
    }

    @Test
    public void streamTerminalRaceRecordsOnce() throws Exception {
        start();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final CyclicBarrier barrier = new CyclicBarrier(2);
            for (int i = 0; i < 1000; i++) {
                final Object key = begin();
                http.serverStream(key, hints(), true).event(1);
                Future<Boolean> done = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return http.endServer(key, 200, null, "complete");
                });
                Future<Boolean> cancel = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return http.endServer(key, null, null, "abort");
                });
                assertTrue("one terminal event in round " + i,
                    done.get(10, TimeUnit.SECONDS) ^ cancel.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1000L, count("http.server.stream.calls[]"));
        assertEquals(0L, count("http.server.calls[]"));
        assertEquals(0L, http.activeRequests());
        assertEquals(0, http.streams().size());
    }

    @Test
    public void fullStreamRegistryIsCountedAsAsyncOverflow() {
        start("tracer.async.max", "2");
        long before = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        assertNotNull(http.earlyStream(new Object[]{"a"}));
        assertNotNull(http.earlyStream(new Object[]{"b"}));
        Object c = new Object[]{"c"};
        assertNull(http.earlyStream(c));
        assertNull(http.stream(c));
        assertEquals(before + 1, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
    }

    /** Plan Decision 7: every emitter of a request counts into the request's one state, early sends included. */
    @Test
    public void secondEmitterOfARequestCountsIntoItsStream() {
        start();
        final Object first = new Object();
        final Object second = new Object();
        final Object third = new Object();
        call("/two", 200, () -> {
            HttpStream s = http.serverStream(first);
            http.stream(first).event(1);
            assertSame(s, http.serverStream(second));
            assertSame(s, http.stream(second));
            http.stream(second).event(2);
            http.earlyStream(third).event(4);
            http.earlyStream(third).sendFailed();
            assertSame(s, http.serverStream(third));
            assertSame(s, http.stream(third));
            http.stream(third).event(8);
        });

        assertEquals(4L, fixture.traceAttrs().get("http.response.stream.events"));
        assertEquals(15L, fixture.traceAttrs().get("http.response.stream.size"));
        assertEquals("disconnect", fixture.traceAttrs().get("http.response.stream.close"));
        assertEquals("all keys freed", 0, http.streams().size());
    }

    /** A collected emitter takes only its own key along: the other one still counts into the request's stream. */
    @Test
    public void collectedEmitterLeavesTheStreamToTheOther() {
        start();
        Object key = begin();
        Object first = new Object();
        Object second = new Object();
        http.bindServer(key);
        HttpStream s = http.serverStream(first);
        assertSame(s, http.serverStream(second));
        http.unbindServer();
        http.stream(first).event(1);

        collect(s, first);
        assertEquals("only the first key is gone", 1, http.streams().size());
        assertSame(s, http.stream(second));
        http.stream(second).event(2);

        assertTrue(http.endServer(key, 200, null, "complete"));
        assertEquals(2L, onlySpan().get("http.response.stream.events"));
        assertEquals(3L, onlySpan().get("http.response.stream.size"));
        assertEquals(0, http.streams().size());
    }

    /** Clears and enqueues the state's weak key of {@code emitter}, as its collection does, then sweeps. */
    private void collect(HttpStream s, Object emitter) {
        for (Object h : s.keyHandles()) {
            if (((Reference<?>) h).get() == emitter) {
                ((Reference<?>) h).clear();
                ((Reference<?>) h).enqueue();
            }
        }
        http.streams().sweep();
    }

    @Test
    public void failedSendOfASecondEmitterEndsTheRequest() {
        start();
        final Object key = new Object();
        final Object second = new Object();
        call("/two", 200, () -> {
            http.serverAsync(key);
            http.serverStream(new Object());
            http.serverStream(second);
            assertTrue(http.streamFailed(http.stream(second), new java.io.IOException("Broken pipe")));
        });
        assertEquals(0L, http.activeRequests());
        assertEquals(1L, count("http.server.stream.calls[]"));
    }

    /** The key of an emitter attached to another request stays with that request. */
    @Test
    public void attachTakesNoStateFromAnotherRequest() {
        start();
        final Object emitter = new Object();
        final Object key = new Object();
        final HttpStream[] s = new HttpStream[1];
        call("/a", 200, () -> {
            http.serverAsync(key);
            s[0] = http.serverStream(emitter);
        });
        call("/b", 200, () -> {
            http.serverStream(new Object());
            assertNotSame(s[0], http.serverStream(emitter));
            assertSame(s[0], http.stream(emitter));
        });
        http.endServer(key, 200, null, "complete");
        assertEquals(0, http.streams().size());
    }

    @Test
    public void refusedAttachIsOneAsyncOverflow() {
        start("tracer.async.max", "1");
        final Object held = new Object();
        assertNotNull(http.earlyStream(held));
        final long before = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        call("/full", 200, () -> {
            assertNotNull("the request is a stream anyway", http.serverStream(new Object()));
            assertEquals(before + 1, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
            assertNotNull(http.serverStream(new Object()));
            assertEquals(before + 2, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
        });
        assertNotNull(http.stream(held));
    }

    @Test
    public void unattachedStreamExpires() throws Exception {
        start("tracer.async.timeout", "1");
        Object emitter = new Object();
        assertNotNull(http.earlyStream(emitter));
        Thread.sleep(20);
        assertNull(http.stream(emitter));
    }

    // tracer.async.timeout: open streams are exempt, up to http.stream.timeout.
    // Real clock: every sleep waits past a limit, so a loaded host only makes it longer.

    @Test
    public void openStreamOutlivesTheAsyncTimeoutAndAPlainAsyncRequestDoesNot() throws Exception {
        start("tracer.async.timeout", "1000");
        // attached by key (WebFlux writers)
        final Object byKey = begin();
        final Map<String, Object> h = hints();
        assertNotNull(http.serverStream(byKey, h, false));
        // attached on a thread bound to the request (MVC initialize)
        final Object byThread = begin();
        final Object emitter = new Object();
        http.bindServer(byThread);
        assertNotNull(http.serverStream(emitter));
        http.unbindServer();
        final Object plain = begin();

        Thread.sleep(1200);

        assertEquals("the scrape sweeps the plain request only", 2.0, active(), 0.0);
        assertNotNull("events are still counted", http.stream(h));
        http.stream(h).event(1);
        assertNotNull(http.stream(emitter));
        http.stream(emitter).event(2);
        assertFalse(http.endServer(plain, 200, null, "complete"));
        assertEquals(out.toString(), 0, out.size());
        assertEquals(0L, count("http.server.calls[]"));

        assertTrue(http.endServer(byKey, 200, null, "complete"));
        assertFalse(http.endServer(byKey, 200, null, "complete"));
        assertEquals(1L, onlySpan().get("http.response.stream.events"));
        assertEquals(1L, count("http.server.stream.calls[]"));

        out.clear();
        assertTrue(http.endServer(byThread, 200, null, "complete"));
        assertFalse(http.endServer(byThread, 200, null, "complete"));
        assertEquals(2L, onlySpan().get("http.response.stream.size"));
        assertEquals(2L, count("http.server.stream.calls[]"));
        assertEquals(0L, count("http.server.calls[]"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void streamWhoseEndIsNeverSeenLeavesAtTheStreamTimeout() throws Exception {
        start("tracer.async.timeout", "500", "http.stream.timeout", "1500");
        final Object key = begin();
        final Map<String, Object> h = hints();
        assertNotNull(http.serverStream(key, h, false));
        final long expired = AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED);

        Thread.sleep(1800);

        assertEquals(0.0, active(), 0.0);
        assertEquals(0, http.registry().size());
        assertEquals(0, http.streams().size());
        assertEquals("the Async Span is forgotten too", -1L,
            fixture.agent().getTracerLib().asyncSpanEnd(key, null));
        assertEquals(expired + 1, AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED));
        assertFalse(http.endServer(key, 200, null, "complete"));
        assertEquals(out.toString(), 0, out.size());
        assertEquals(0L, count("http.server.stream.calls[]"));
        assertEquals(0L, count("http.server.calls[]"));
    }

    @Test
    public void streamTimeoutIsNeverBelowTheAsyncTimeout() throws Exception {
        start("tracer.async.timeout", "60000", "http.stream.timeout", "1");
        final Object key = begin();
        final Map<String, Object> h = hints();
        assertNotNull(http.serverStream(key, h, false));

        Thread.sleep(20);

        assertEquals(1.0, active(), 0.0);
        assertNotNull(http.stream(h));
        assertTrue(http.endServer(key, 200, null, "complete"));
        assertEquals("complete", onlySpan().get("http.response.stream.close"));
    }

    @Test
    public void utf8LengthCountsWithoutEncoding() {
        assertEquals(0L, HttpModule.utf8Length(""));
        assertEquals(5L, HttpModule.utf8Length("hello"));
        assertEquals(2L, HttpModule.utf8Length("\u00e9"));
        assertEquals(3L, HttpModule.utf8Length("\u20ac"));
        assertEquals(4L, HttpModule.utf8Length("\ud83d\ude00"));
        assertEquals(0L, HttpModule.utf8Length(null));
    }
}
