package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.HookResponse;
import com.jitlogic.zorka.instrument.test.modules.HttpExtTestModule;
import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * {@link HttpModule#serverMetric}: a call metric of another Module, recorded once with the server request it was
 * registered on.
 */
public class HttpServerMetricUnitTest {

    /** A call metric that keeps its calls. */
    private static final class Calls implements CallMetric {
        final List<Long> nanos = Collections.synchronizedList(new ArrayList<Long>());
        /** {@code error.type} and the labels of each call. */
        final List<String> calls = Collections.synchronizedList(new ArrayList<String>());

        @Override
        public void record(long durationNanos, String errorType, String... labelValues) {
            nanos.add(durationNanos);
            calls.add(errorType + Arrays.toString(labelValues));
        }

        @Override
        public void setTotals(long count, long sumNanos, String... labelValues) {
            throw new UnsupportedOperationException();
        }
    }

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture fixture;
    private HttpModule http;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private final Calls metric = new Calls();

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

    /** A sync servlet request; {@code hook} runs on its thread while it is open. */
    private void call(int status, Runnable hook) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest("/a", "GET", null));
        rec.put("RESP", new HookResponse(status, hook));
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    /** Begins a keyed async request; @return its key */
    private Object begin() {
        Map<String, String> key = new HashMap<String, String>();
        assertTrue(http.serverBeginAsync(key, HttpExtTestModule.MAP_CARRIER));
        return key;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void aSyncRequestRecordsOneCallWithTheDurationOfTheRequest() {
        start();
        call(200, () -> {
            http.serverMetric(metric, "echo");
            sleep(20);
        });

        assertEquals(Collections.singletonList("null[echo]"), metric.calls);
        long serverMs = ((Number) fixture.zabbix("http.server.time[]")).longValue();
        assertTrue("time " + serverMs, serverMs >= 20);
        assertEquals(serverMs, metric.nanos.get(0) / 1e6, 1.0);
    }

    @Test
    public void theCallHasTheErrorTypeOfTheRequest() {
        start();
        call(503, () -> http.serverMetric(metric, "echo"));
        call(200, () -> {
            http.serverMetric(metric, "echo");
            http.setServerError(new IllegalStateException("boom"));
        });

        assertEquals(Arrays.asList("503[echo]", "java.lang.IllegalStateException[echo]"), metric.calls);
    }

    @Test
    public void aKeyedRequestEndedOnAnotherThreadRecordsOneCall() throws Exception {
        start();
        Object key = begin();
        http.serverMetric(key, metric, "echo");
        Thread t = new Thread(() -> {
            http.endServer(key, 200, null, "complete");
            http.endServer(key, 200, null, "abort");
        });
        t.start();
        t.join();

        assertEquals(Collections.singletonList("null[echo]"), metric.calls);
    }

    @Test
    public void anExpiredRequestRecordsNone() {
        start("tracer.async.timeout", "1");
        Object key = begin();
        http.serverMetric(key, metric, "echo");
        sleep(20);
        taskScheduler.runCycle("*");

        assertFalse(http.serverOpen(key));
        assertFalse(http.endServer(key, 200, null, "complete"));
        assertEquals(Collections.emptyList(), metric.calls);
    }

    @Test
    public void aSecondRegistrationReplacesTheFirst() {
        start();
        Calls other = new Calls();
        call(200, () -> {
            http.serverMetric(other, "first");
            http.serverMetric(metric, "second", "label");
        });

        assertEquals(Collections.emptyList(), other.calls);
        assertEquals(Collections.singletonList("null[second, label]"), metric.calls);
    }

    @Test
    public void aKeyWithoutARequestMeansTheRequestOfTheThread() {
        start();
        call(200, () -> http.serverMetric(new Object(), metric, "echo"));

        assertEquals(Collections.singletonList("null[echo]"), metric.calls);
    }

    @Test
    public void withoutAnOpenRequestOrAMetricNothingHappens() {
        start();
        http.serverMetric(metric, "none");
        http.serverMetric(new Object(), metric, "none");
        call(200, () -> http.serverMetric(null, "none"));
        call(200, null);

        assertEquals(Collections.emptyList(), metric.calls);
        assertEquals(2L, fixture.zabbix("http.server.calls[]"));
    }

    @Test
    public void itIsRecordedWithoutHttpStats() {
        start("http.stats", "no");
        call(200, () -> http.serverMetric(metric, "echo"));

        assertEquals(Collections.singletonList("null[echo]"), metric.calls);
    }

    @Test
    public void aStreamingResponseRecordsItToo() {
        start();
        Object key = begin();
        http.serverMetric(key, metric, "echo");
        assertNotNull(http.serverStream(key, new Object(), false));
        http.endServer(key, 200, null, "complete");

        assertEquals(Collections.singletonList("null[echo]"), metric.calls);
    }

    @Test
    public void aMetricThatThrowsLeavesTheEndOfTheRequestAlone() {
        start();
        Object key = begin();
        http.serverMetric(key, new CallMetric() {
            @Override
            public void record(long durationNanos, String errorType, String... labelValues) {
                throw new InjectedFault("record");
            }

            @Override
            public void setTotals(long count, long sumNanos, String... labelValues) {
            }
        }, "echo");
        http.setServerAttr(key, "app.k", "v");

        assertTrue(http.endServer(key, 200, null, "complete"));
        assertFalse(http.serverOpen(key));
        assertEquals(1L, fixture.zabbix("http.server.calls[]"));
        assertEquals(out.toString(), 1, out.size());
        assertEquals("v", out.get(0).getAttr(fixture.symbols().symbolId("app.k")));
    }
}
