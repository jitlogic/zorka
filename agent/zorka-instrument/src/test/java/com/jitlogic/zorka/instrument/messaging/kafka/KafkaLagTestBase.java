package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.metrics.CounterCell;
import com.jitlogic.zorka.core.metrics.GaugeCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;
import org.junit.Before;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

/**
 * Agent with Module {@code messaging/kafka} over the kafka-clients fakes, driven through {@code KafkaLagScenarios},
 * with collection cycles run by {@link TestTaskScheduler}.
 */
public abstract class KafkaLagTestBase {

    static final String APP = "com.example.kafkaapp.KafkaLagScenarios";
    static final String LAG = "messaging.kafka.consumer.lag";
    static final String REBALANCES = "messaging.kafka.consumer.rebalances";

    private TaskScheduler savedScheduler;
    private TestTaskScheduler scheduler;
    protected InstrumentFixture f;
    private TransformingLoader app;

    @Before
    public void installScheduler() {
        savedScheduler = TaskScheduler.instance();
        scheduler = TestTaskScheduler.instance();
        AgentDiagnostics.clear(AgentDiagnostics.STATE_DROPPED);
    }

    @After
    public void tearDown() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    protected void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("messaging/kafka").tracer(true);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), "org.apache.kafka.", "com.example.kafkaapp.");
        call("resetHostileCalls");
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    protected void cycle() {
        scheduler.runCycle("*");
    }

    /** Label values (and the error type) of each series of a metric to its value. */
    protected Map<String, Double> series(String otelName) {
        Map<String, Double> ret = new TreeMap<String, Double>();
        StoredMetric<?> m = f.agent().getMetricStore().find(otelName);
        if (m == null) {
            return ret;
        }
        for (Series<?> s : m.series()) {
            Object c = s.cell();
            double v = c instanceof GaugeCell ? ((GaugeCell) c).value() : ((CounterCell) c).value();
            ret.put(Arrays.toString(s.labelValues()) + (s.errorType() != null ? " " + s.errorType() : ""), v);
        }
        return ret;
    }

    protected static Map<String, Double> map(Object... kv) {
        Map<String, Double> ret = new TreeMap<String, Double>();
        for (int i = 0; i < kv.length; i += 2) {
            ret.put((String) kv[i], ((Number) kv[i + 1]).doubleValue());
        }
        return ret;
    }

    /** Keeps the consumers strongly reachable up to here (they are tracked weakly). */
    protected static void reachable(Object... consumers) {
        assertEquals(consumers.length, Arrays.asList(consumers).size());
    }

    protected static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
