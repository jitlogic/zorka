/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.metrics;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.PerfRecord;
import com.jitlogic.zorka.common.tracedata.PerfSample;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.metrics.*;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** Scheduling of the {@link MetricCollector}, its cycle and the samples it exports. */
public class MetricCollectorUnitTest {

    private TaskScheduler saved;
    private TestTaskScheduler scheduler;
    private MetricStore store;
    private MetricCollector collector;
    private final List<SymbolicRecord> submitted = new ArrayList<SymbolicRecord>();
    private final ZorkaSubmitter<SymbolicRecord> sink = r -> submitted.add(r);

    @Before
    public void setUp() {
        saved = TaskScheduler.instance();
        scheduler = TestTaskScheduler.instance();
        store = new MetricStore(() -> 2);
        collector = new MetricCollector(store, 7, () -> 10000, () -> 10000);
        store.addListener(collector);
    }

    @After
    public void restoreScheduler() throws Exception {
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, saved);
    }

    private StoredCall call(String name, String unit) {
        return (StoredCall) store.declare(new MetricDefinition(MetricKind.CALL, name, unit, null, "route"), null);
    }

    private PerfRecord cycle() {
        submitted.clear();
        scheduler.runCycle("*");
        assertTrue(submitted.size() <= 1);
        return submitted.isEmpty() ? null : (PerfRecord) submitted.get(0);
    }

    private static List<String> render(PerfRecord r) {
        List<String> l = new ArrayList<String>();
        for (PerfSample s : r.getSamples()) {
            OtelSample o = (OtelSample) s;
            l.add(o.otelName() + (o.suffix() != null ? ":" + o.suffix() : "") + o.getMetric().getAttrs()
                    + (o.le() != null ? " le=" + o.le() : "") + " " + o.getValue());
        }
        return l;
    }

    @Test
    public void testScheduledFromTheFirstMetricUntilTheLastIsRemovedAndAgain() {
        assertTrue(scheduler.getScheduled().isEmpty());
        StoredCall a = call("a.duration", "s");
        StoredCall b = call("b.duration", "s");
        assertEquals(1, scheduler.getScheduled().size());
        assertSame(collector, scheduler.getScheduled().get(0));

        store.release(a);
        assertEquals(1, scheduler.getScheduled().size());
        store.release(b);
        assertTrue(scheduler.getScheduled().isEmpty());

        call("c.duration", "s");
        assertEquals(1, scheduler.getScheduled().size());
    }

    @Test
    public void testNonPositiveIntervalFallsBackToTheDefaultAndDeclarationsDoNotThrow() {
        for (int bad : new int[]{0, -5}) {
            MetricStore st = new MetricStore(() -> 2);
            st.addListener(new MetricCollector(st, 7, () -> bad, () -> 10000));
            int before = scheduler.getIntervals().size();
            long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

            st.declare(new MetricDefinition(MetricKind.CALL, "a.duration", "s", null, "route"), null);
            st.declare(new MetricDefinition(MetricKind.CALL, "b.duration", "s", null, "route"), null);

            assertEquals("interval " + bad, before + 1, scheduler.getIntervals().size());
            assertEquals("interval " + bad, Long.valueOf(MetricCollector.DEFAULT_INTERVAL_MS),
                    scheduler.getIntervals().get(before));
            assertEquals("config error for " + bad, errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        }
    }

    @Test
    public void testWithoutSinkACycleRunsObserversAndRollsButSubmitsNothing() {
        StoredCall a = call("a.duration", "s");
        final int[] runs = {0};
        store.onCollect(() -> runs[0]++);
        a.enter();
        cycle();
        assertEquals(1, runs[0]);
        assertEquals(1, a.lastIntervalPeak());
        assertTrue(submitted.isEmpty());
    }

    @Test
    public void testObserversRunBeforeTheRollAndTheRecordComesLast() {
        final StoredCall a = call("a.duration", "s");
        store.onCollect(() -> a.record(5000000L, null, "/x")); // max of this interval, seen by the roll
        collector.exportTo(sink);
        PerfRecord r = cycle();
        assertEquals(MetricCollector.LABEL, r.getLabel());
        assertEquals(7, r.getScannerId());
        assertEquals(5000000L, a.series().get(0).cell().lastMax());
        assertEquals("a.duration:count{route=/x} 1", render(r).get(1));
    }

    @Test
    public void testThrowingObserverDoesNotStopTheExport() {
        StoredCall a = call("a.duration", "s");
        store.onCollect(() -> {
            throw new IllegalStateException("boom");
        });
        a.record(1000L, null, "/x");
        collector.exportTo(sink);
        assertNotNull(cycle());
        assertNotNull(cycle());
    }

    @Test
    public void testSamplesPerMetricAndSeriesWithErrorTypeAndOverflowLast() {
        StoredCall a = call("a.duration", "s");
        StoredCall m = call("m.duration", "ms");
        StoredCounter c = (StoredCounter) store.declare(
                new MetricDefinition(MetricKind.COUNTER, "c.count", "1", null, "route"), null);
        StoredGauge g = (StoredGauge) store.declare(new MetricDefinition(MetricKind.GAUGE, "g.level", "1", null), null);
        a.record(1500000000L, null, "/b");
        a.record(500000000L, null, "/b");
        a.record(250000000L, "500", "/b");
        a.record(1000000000L, null, "/c"); // third series: past metrics.series.max = 2
        m.record(3000000L, null, (String) null);
        c.add(4, "/b");
        g.set(2.5);
        collector.exportTo(sink);

        assertEquals(java.util.Arrays.asList(
                "a.duration:bucket{route=/b} le=Infinity 2",
                "a.duration:count{route=/b} 2",
                "a.duration:sum{route=/b} 2.0",
                "a.duration:bucket{route=/b, error.type=500} le=Infinity 1",
                "a.duration:count{route=/b, error.type=500} 1",
                "a.duration:sum{route=/b, error.type=500} 0.25",
                "a.duration:bucket{otel.metric.overflow=true} le=Infinity 1",
                "a.duration:count{otel.metric.overflow=true} 1",
                "a.duration:sum{otel.metric.overflow=true} 1.0",
                "m.duration:bucket{} le=Infinity 1",
                "m.duration:count{} 1",
                "m.duration:sum{} 3.0",
                "c.count{route=/b} 4",
                "g.level{} 2.5"), render(cycle()));
    }

    @Test
    public void testSumPastLongMaxNanosStaysPositiveAndCorrect() {
        StoredCall a = call("a.duration", "s");
        a.record(Long.MAX_VALUE, null, "/a");
        a.record(Long.MAX_VALUE, null, "/a");
        a.record(1000000007L, null, "/a");
        collector.exportTo(sink);

        double sum = -1, count = -1;
        for (PerfSample s : cycle().getSamples()) {
            OtelSample o = (OtelSample) s;
            if ("sum".equals(o.suffix())) {
                sum = ((Number) o.getValue()).doubleValue();
            } else if ("count".equals(o.suffix())) {
                count = ((Number) o.getValue()).doubleValue();
            }
        }
        assertEquals(3.0, count, 0.0);
        assertTrue("sum must not wrap negative: " + sum, sum > 0);
        double expected = (2.0 * Long.MAX_VALUE + 1000000007L) / 1e9;
        assertEquals(expected, sum, expected * 1e-12);
    }
}
