package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.CounterCell;
import com.jitlogic.zorka.core.metrics.GaugeCell;
import com.jitlogic.zorka.core.metrics.MetricListener;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredCall;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.metrics.StoredGauge;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.instrument.test.modules.MetricTestModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.FixtureGolden;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Declared metrics through fixture Modules ({@link TestModules#metrics()}): the golden {@code metric} lines per
 * configuration ({@code src/test/resources/fixtures/metrics/<case>.txt}), what the Spy processors of a Module's
 * Probes put into the agent's store, sharing between Modules, and release when Modules stop.
 */
public class MetricsStoreUnitTest {

    private static final String CALL = MetricTestModules.CALL;

    private static InstrumentFixture start(String modules, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(TestModules.metrics()).tracer(true)
            .modules(modules.split(","));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        return b.start();
    }

    private static Map<String, Object> rec(Object time, String route, String method) {
        Map<String, Object> r = new HashMap<String, Object>();
        r.put("T", time);
        r.put("ROUTE", route);
        r.put("METHOD", method);
        return r;
    }

    private static <C> Series<C> series(StoredMetric<C> m, String errorType, String... labels) {
        for (Series<C> s : m.series()) {
            if (java.util.Arrays.equals(labels, s.labelValues())
                    && (errorType == null ? s.errorType() == null : errorType.equals(s.errorType()))) {
                return s;
            }
        }
        return null;
    }

    private static StoredCall call(InstrumentFixture f) {
        return (StoredCall) f.agent().getMetricStore().find(CALL);
    }

    @Test
    public void testEnabledGroupDeclaresItsMetricsInTheGoldenSnapshot() throws IOException {
        FixtureGolden.check("metrics", TestModules.metrics(), "enabled", "test/metrics", f -> {
            assertEquals(3, f.agent().getMetricStore().metrics().size());
            assertEquals(3, f.slots().get(0).metrics().size());
        });
    }

    @Test
    public void testDisabledGroupDeclaresNothingAndItsProcessorsPassRecordsThrough() throws IOException {
        FixtureGolden.check("metrics", TestModules.metrics(), "disabled", "test/metrics", f -> {
            MetricTestModules.Declaring m = f.module(MetricTestModules.Declaring.class);
            assertFalse(m.group.enabled());
            assertTrue(f.agent().getMetricStore().metrics().isEmpty());
            assertTrue(f.slots().get(0).metrics().isEmpty());
            assertFalse(f.sdefs().containsKey("FX_CALLS"));

            Spy spy = f.agent().getSpyLib();
            Map<String, Object> r = rec(10L, "/a", "GET");
            Map<String, Object> before = new HashMap<String, Object>(r);
            assertSame(r, spy.callStats(m.calls, "T", "ROUTE", "METHOD").process(r));
            assertSame(r, spy.callEnter(m.calls).process(r));
            assertSame(r, spy.count(m.hits, "ROUTE").process(r));
            assertEquals(before, r);
            m.level.set(1.0);
            assertTrue(f.agent().getMetricStore().metrics().isEmpty());
        });
    }

    @Test
    public void testCallsOfTheFixtureAreCountedPerRouteMethodAndErrorType() {
        try (InstrumentFixture f = start("test/metrics")) {
            f.run("FX_CALLS", rec(1000000L, "/a", "GET"), Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
            f.run("FX_CALLS", rec(2500000L, "/a", "GET"), Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
            Map<String, Object> failed = rec(400000L, "/a", "GET");
            failed.put(Spy.ERROR_TYPE, "500");
            f.run("FX_CALLS", failed, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);

            StoredCall m = call(f);
            assertEquals(2, m.series().size());
            CallCell ok = series(m, null, "/a", "GET").cell();
            assertEquals(2, ok.count());
            assertEquals(3500000L, ok.sumNanos(), 0.0);
            CallCell err = series(m, "500", "/a", "GET").cell();
            assertEquals(1, err.count());
            assertEquals(400000L, err.sumNanos(), 0.0);
            for (CallCell c : new CallCell[]{ok, err}) {
                assertArrayEquals(new double[]{Double.POSITIVE_INFINITY}, c.bounds(), 0.0);
                assertEquals(c.count(), c.bucket(0));
            }
            assertEquals(0, m.inFlight());
        }
    }

    @Test
    public void testCallEnterAndStatsOfOverlappingCallsGiveThePeak() {
        try (InstrumentFixture f = start("test/metrics")) {
            List<Map<String, Object>> calls = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < 3; i++) {
                Map<String, Object> r = rec(100L * (i + 1), "/a", "GET");
                calls.add(r);
                f.run("FX_CALLS", r, Spy.ON_ENTER);
            }
            for (Map<String, Object> r : calls) {
                f.run("FX_CALLS", r, Spy.ON_RETURN, Spy.ON_SUBMIT);
            }
            f.agent().getMetricStore().rollInterval();

            assertEquals(3, call(f).lastIntervalPeak());
            assertEquals(300, series(call(f), null, "/a", "GET").cell().lastMax());
        }
    }

    @Test
    public void testCountAndObserverFeedTheCounterAndTheGauge() {
        try (InstrumentFixture f = start("test/metrics")) {
            f.run("FX_COUNT", rec(1L, "/a", "GET"), Spy.ON_SUBMIT);
            f.run("FX_COUNT", rec(1L, "/a", "GET"), Spy.ON_SUBMIT);
            f.run("FX_COUNT", rec(1L, "/b", "GET"), Spy.ON_SUBMIT);
            f.agent().getMetricStore().runObservers();

            StoredCounter hits = (StoredCounter) f.agent().getMetricStore().find("fixture.request.count");
            assertEquals(2, series(hits, null, "/a").cell().value());
            assertEquals(1, series(hits, null, "/b").cell().value());
            StoredGauge level = (StoredGauge) f.agent().getMetricStore().find("fixture.queue.depth");
            assertEquals(MetricTestModules.LEVEL, series(level, null).cell().value(), 0.0);
            assertEquals(1, f.module(MetricTestModules.Declaring.class).observed.get());
        }
    }

    @Test
    public void testTheSeriesCapIsTakenFromTheConfiguration() {
        try (InstrumentFixture f = start("test/metrics", "metrics.series.max", "3")) {
            long before = AgentDiagnostics.get(AgentDiagnostics.METRIC_OVERFLOWS);
            for (int i = 0; i < 4; i++) {
                f.run("FX_COUNT", rec(1L, "/r" + i, "GET"), Spy.ON_SUBMIT);
            }

            StoredCounter hits = (StoredCounter) f.agent().getMetricStore().find("fixture.request.count");
            List<Series<CounterCell>> all = hits.series();
            assertEquals(4, all.size());
            assertTrue(all.get(3).overflow());
            assertEquals(1, all.get(3).cell().value());
            assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.METRIC_OVERFLOWS) - before);
        }
    }

    @Test
    public void testModulesDeclaringTheSameMetricFeedOneSetOfSeriesUntilBothStop() {
        try (InstrumentFixture f = start("test/metrics,test/metrics-same")) {
            MetricStore store = f.agent().getMetricStore();
            final List<String> removed = new ArrayList<String>();
            store.addListener(new MetricListener() {
                public void metricAdded(StoredMetric<?> metric) {
                }

                public void metricRemoved(StoredMetric<?> metric) {
                    removed.add(metric.definition().otelName());
                }
            });
            MetricTestModules.Declaring a = f.module(MetricTestModules.Declaring.class);
            MetricTestModules.Same b = f.module(MetricTestModules.Same.class);
            assertSame(a.calls, b.calls);
            assertEquals(3, store.metrics().size());

            a.calls.record(10, null, "/a", "GET");
            b.calls.record(20, null, "/a", "GET");
            assertEquals(1, call(f).series().size());
            assertEquals(2, call(f).series().get(0).cell().count());
            assertEquals(0, f.configErrors());

            ModuleSlot first = slot(f, "test/metrics"), second = slot(f, "test/metrics-same");
            first.stop();
            assertNotNull(store.find(CALL));
            assertEquals(2, call(f).series().get(0).cell().count());
            assertNull(store.find("fixture.request.count")); // only the first Module declared it
            store.runObservers();
            assertEquals(0, a.observed.get()); // its observer went with it

            second.stop();
            assertNull(store.find(CALL));
            assertTrue(store.metrics().isEmpty());
            assertEquals(1, java.util.Collections.frequency(removed, CALL));
        }
    }

    private static ModuleSlot slot(InstrumentFixture f, String id) {
        for (ModuleSlot s : f.slots()) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        throw new IllegalArgumentException(id);
    }

    @Test
    public void testMismatchingDeclarationIsOneConfigurationErrorAndRecordsNothing() {
        try (InstrumentFixture f = start("test/metrics,test/metrics-mismatch")) {
            MetricTestModules.Declaring a = f.module(MetricTestModules.Declaring.class);
            MetricTestModules.Mismatch b = f.module(MetricTestModules.Mismatch.class);

            assertEquals(1, f.configErrors());
            b.calls.record(5, null, "/a", "GET");
            b.calls.setTotals(3, 30, "/b", "GET");

            assertTrue(call(f).series().isEmpty());
            assertEquals("s", call(f).definition().unit());
            assertNotSame(a.calls, b.calls);
            assertTrue(slot(f, "test/metrics-mismatch").metrics().isEmpty());
        }
    }

    @Test
    public void testFamilyUsedByAnotherMetricIsOneConfigurationErrorAndNoKeys() {
        try (InstrumentFixture f = start("test/metrics,test/metrics-family")) {
            MetricStore store = f.agent().getMetricStore();

            assertEquals(1, f.configErrors());
            assertTrue(store.find(CALL).familyAccepted());
            StoredMetric<?> other = store.find("fixture.other.duration");
            assertNotNull(other);
            assertFalse(other.familyAccepted());
            f.module(MetricTestModules.Family.class).calls.record(5, null, "/a");
            assertEquals(1, other.series().size());
        }
    }
}
