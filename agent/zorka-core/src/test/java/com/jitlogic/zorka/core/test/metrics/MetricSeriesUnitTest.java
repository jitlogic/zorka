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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.CounterCell;
import com.jitlogic.zorka.core.metrics.GaugeCell;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredCall;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.metrics.StoredGauge;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Series, values, cap and overflow series of the metrics in a {@link MetricStore}. */
public class MetricSeriesUnitTest {

    private MetricStore store = new MetricStore(() -> 1000);

    @Before
    public void clearCounters() {
        AgentDiagnostics.clear(AgentDiagnostics.CONFIG_ERRORS);
        AgentDiagnostics.clear(AgentDiagnostics.METRIC_OVERFLOWS);
    }

    private StoredCall call(String... labels) {
        return (StoredCall) store.declare(new MetricDefinition(MetricKind.CALL, "t.duration", "s", null, labels), null);
    }

    private StoredCounter counter(String... labels) {
        return (StoredCounter) store.declare(new MetricDefinition(MetricKind.COUNTER, "t.count", "1", null, labels), null);
    }

    private StoredGauge gauge(String... labels) {
        return (StoredGauge) store.declare(new MetricDefinition(MetricKind.GAUGE, "t.level", "1", null, labels), null);
    }

    private static <C> Series<C> find(List<Series<C>> all, String errorType, String... labels) {
        for (Series<C> s : all) {
            if (java.util.Arrays.equals(labels, s.labelValues())
                    && (errorType == null ? s.errorType() == null : errorType.equals(s.errorType()))) {
                return s;
            }
        }
        return null;
    }

    @Test
    public void testCallsAreCountedPerLabelValuesAndErrorType() {
        StoredCall m = call("route", "method");

        m.record(100, null, "/a", "GET");
        m.record(250, null, "/a", "GET");
        m.record(40, "500", "/a", "GET");
        m.record(7, null, "/b", "GET");

        List<Series<CallCell>> all = m.series();
        assertEquals(3, all.size());
        CallCell ok = find(all, null, "/a", "GET").cell();
        assertEquals(2, ok.count());
        assertEquals(350, ok.sumNanos(), 0.0);
        CallCell err = find(all, "500", "/a", "GET").cell();
        assertEquals(1, err.count());
        assertEquals(40, err.sumNanos(), 0.0);
        assertEquals(1, find(all, null, "/b", "GET").cell().count());
        assertEquals(1, find(all, null, "/b", "GET").cell().bucket(0) );
    }

    @Test
    public void testCallCellHasOneInfiniteBucketEqualToItsCount() {
        StoredCall m = call("route");
        m.record(5, null, "/a");
        m.record(9, null, "/a");

        CallCell cell = m.series().get(0).cell();

        assertArrayEquals(new double[]{Double.POSITIVE_INFINITY}, cell.bounds(), 0.0);
        assertEquals(2, cell.bucket(0));
        assertEquals(cell.count(), cell.bucket(0));
    }

    @Test
    public void testSubMicrosecondRestsAddUpExactly() {
        StoredCall m = call("gc");
        m.record(1999, null, "young");
        m.record(1999, null, "young");
        m.setTotals(3, 2999, "old");

        assertEquals(3998.0, find(m.series(), null, "young").cell().sumNanos(), 0.0);
        assertEquals(2999.0, find(m.series(), null, "old").cell().sumNanos(), 0.0);
    }

    @Test
    public void testSetTotalsReplacesTheCumulativeValues() {
        StoredCall m = call("gc");
        m.setTotals(5, 500, "young");
        m.setTotals(8, 900, "young");

        CallCell cell = m.series().get(0).cell();

        assertEquals(1, m.series().size());
        assertEquals(8, cell.count());
        assertEquals(900, cell.sumNanos(), 0.0);
        assertEquals(8, cell.bucket(0));
    }

    @Test
    public void testCounterAddsAndSetTotalReplaces() {
        StoredCounter m = counter("kind");
        m.add(2, "a");
        m.add(3, "a");
        m.add(1, "b");

        assertEquals(5, m.series().get(0).cell().value());
        assertEquals(1, m.series().get(1).cell().value());

        m.setTotal(40, "a");
        assertEquals(40, m.series().get(0).cell().value());
    }

    @Test
    public void testGaugeSetsAndRemovesSeries() {
        StoredGauge m = gauge("pool");
        m.set(1.5, "x");
        m.set(2.5, "x");
        m.set(7.0, "y");

        assertEquals(2, m.series().size());
        assertEquals(2.5, find(m.series(), null, "x").cell().value(), 0.0);

        m.remove("x");
        m.remove("nothing");

        assertEquals(1, m.series().size());
        assertEquals(7.0, m.series().get(0).cell().value(), 0.0);
    }

    @Test
    public void testNullLabelValueIsAnAbsentLabelOfItsOwn() {
        StoredCounter m = counter("a", "b");
        m.add(1, "x", null);
        m.add(1, "x", null);
        m.add(1, "x", "y");

        assertEquals(2, m.series().size());
        assertNull(m.series().get(0).labelValues()[1]);
    }

    @Test
    public void testCallerMayReuseTheLabelArray() {
        StoredCounter m = counter("a");
        String[] labels = new String[]{"x"};
        m.add(1, labels);
        labels[0] = "y";
        m.add(1, labels);

        assertEquals(2, m.series().size());
        assertEquals("x", m.series().get(0).labelValues()[0]);
    }

    @Test
    public void testWrongLabelCountSkipsTheUpdateAndWarnsOncePerMetric() {
        StoredCounter m = counter("a", "b");

        try (MetricLogCapture log = new MetricLogCapture()) {
            m.add(1, "x");
            m.add(1, "x", "y", "z");
            m.add(1, (String[]) null);

            assertTrue(m.series().isEmpty());
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "t.count").size());
        }
    }

    @Test
    public void testSeriesBeyondTheCapGoToOneOverflowSeries() {
        StoredCounter m = counter("id");
        try (MetricLogCapture log = new MetricLogCapture()) {
            for (int i = 0; i < 1001; i++) {
                m.add(1, "id" + i);
            }

            List<Series<CounterCell>> all = m.series();
            assertEquals(1001, all.size());
            int labelled = 0, overflow = 0;
            long total = 0;
            for (Series<CounterCell> s : all) {
                total += s.cell().value();
                if (s.overflow()) {
                    overflow++;
                    assertArrayEquals(new String[0], s.labelValues());
                } else {
                    labelled++;
                }
            }
            assertEquals(1000, labelled);
            assertEquals(1, overflow);
            assertEquals(1001, total);
            assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.METRIC_OVERFLOWS));
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "t.count").size());

            m.add(1, "id-more");
            m.add(1, "id5"); // an existing series still counts normally
            assertEquals(2, AgentDiagnostics.get(AgentDiagnostics.METRIC_OVERFLOWS));
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "t.count").size());
        }
    }

    @Test
    public void testCapIsTakenFromTheSupplierWhenTheMetricIsCreated() {
        store = new MetricStore(() -> 10);
        StoredCounter m = counter("id");
        for (int i = 0; i < 11; i++) {
            m.add(1, "id" + i);
        }

        assertEquals(11, m.series().size());
        int overflow = 0;
        for (Series<CounterCell> s : m.series()) {
            if (s.overflow()) {
                overflow++;
            }
        }
        assertEquals(1, overflow);
    }

    @Test
    public void testCallOverflowCountsErrorTypesAsSeriesAndDropsTheErrorTypeOfTheOverflowSeries() {
        store = new MetricStore(() -> 2);
        StoredCall m = call("r");
        m.record(1, null, "a");
        m.record(1, "500", "a");
        m.record(10, null, "b"); // third key
        m.record(20, "404", "b");

        List<Series<CallCell>> all = m.series();
        assertEquals(3, all.size());
        Series<CallCell> over = null;
        for (Series<CallCell> s : all) {
            if (s.overflow()) {
                over = s;
            }
        }
        assertNotNull(over);
        assertNull(over.errorType());
        assertEquals(2, over.cell().count());
        assertEquals(30, over.cell().sumNanos(), 0.0);
    }

    @Test
    public void testRollIntervalMovesMaxAndPeakToTheLastIntervalValues() {
        StoredCall m = call("r");
        m.record(30, null, "a");
        m.record(90, null, "a");
        m.record(50, "x", "a");
        CallCell ok = find(m.series(), null, "a").cell();
        assertEquals(90, ok.max());
        assertEquals(0, ok.lastMax());

        m.enter();
        m.enter();
        m.enter();
        m.exit();
        m.exit();
        m.exit();
        store.rollInterval();

        assertEquals(0, ok.max());
        assertEquals(90, ok.lastMax());
        assertEquals(3, m.lastIntervalPeak());
        assertEquals(0, m.inFlight());

        store.rollInterval();

        assertEquals(0, ok.lastMax());
        assertEquals(0, m.lastIntervalPeak());
    }

    @Test
    public void testPeakOfTheNextIntervalStartsAtTheCallsStillInFlight() {
        StoredCall m = call("r");
        m.enter();
        m.enter();
        store.rollInterval();
        assertEquals(2, m.lastIntervalPeak());
        store.rollInterval();
        assertEquals(2, m.lastIntervalPeak()); // both calls are still running
        m.exit();
        m.exit();
        store.rollInterval();
        assertEquals(2, m.lastIntervalPeak()); // the peak of the interval in which they ended
        store.rollInterval();
        assertEquals(0, m.lastIntervalPeak());
    }

    @Test
    public void testConcurrentRecordsAreAllCountedAndSeriesStayWithinTheCap() throws Exception {
        store = new MetricStore(() -> 50);
        final StoredCall m = call("r");
        final int threads = 8, per = 20000;
        final CountDownLatch go = new CountDownLatch(1);
        Thread[] ts = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            ts[t] = new Thread(new Runnable() {
                public void run() {
                    try {
                        go.await();
                    } catch (InterruptedException e) {
                        return;
                    }
                    for (int i = 0; i < per; i++) {
                        m.record(2, null, "k" + (i % 80));
                    }
                }
            });
            ts[t].start();
        }
        go.countDown();
        for (Thread t : ts) {
            t.join();
        }

        long count = 0;
        double sum = 0;
        int labelled = 0;
        for (Series<CallCell> s : m.series()) {
            count += s.cell().count();
            sum += s.cell().sumNanos();
            if (!s.overflow()) {
                labelled++;
            }
        }
        assertEquals((long) threads * per, count);
        assertEquals(2.0 * threads * per, sum, 0.0);
        assertEquals(50, labelled);
        assertEquals(51, m.series().size());
    }

    @Test(timeout = 30000)
    public void testSetTotalsNeverExposesAResetValue() throws Exception {
        final StoredCall m = call("r");
        final int last = 200000;
        m.setTotals(1, 1999, "x"); // the series exists before the threads start
        final CallCell c = m.series().get(0).cell();
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicReference<String> failure = new AtomicReference<String>();

        Thread writer = new Thread(new Runnable() {
            public void run() {
                for (int k = 2; k <= last; k++) {
                    m.setTotals(k, k * 1000L + 999, "x");
                }
                done.set(true);
            }
        });
        writer.start();

        long count = 1, sum = 1999, bucket = 1; // both totals only rise: a drop or a 0 is a reset window
        while (!done.get() && failure.get() == null) {
            long cnt = c.count();
            long snm = (long) c.sumNanos();
            long bkt = c.bucket(0);
            if (cnt == 0 || cnt < count) {
                failure.set("count " + cnt + " after " + count);
            } else if (snm == 0 || snm < sum) {
                failure.set("sumNanos " + snm + " after " + sum);
            } else if (bkt == 0 || bkt < bucket) {
                failure.set("bucket " + bkt + " after " + bucket);
            }
            count = cnt;
            sum = snm;
            bucket = bkt;
        }
        writer.join();

        assertNull(failure.get(), failure.get());
        assertEquals(last, c.count());
        assertEquals(last * 1000.0 + 999, c.sumNanos(), 0.0);
        assertEquals(last, c.bucket(0));
    }

    @Test(timeout = 30000)
    public void testSetTotalNeverExposesAResetValue() throws Exception {
        final StoredCounter m = counter("r");
        final int last = 200000;
        m.setTotal(1, "x"); // the series exists before the threads start
        final CounterCell c = m.series().get(0).cell();
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicReference<String> failure = new AtomicReference<String>();

        Thread writer = new Thread(new Runnable() {
            public void run() {
                for (int k = 2; k <= last; k++) {
                    m.setTotal(k, "x");
                }
                done.set(true);
            }
        });
        writer.start();

        long value = 1; // the total only rises: a drop or a 0 is a reset window
        while (!done.get() && failure.get() == null) {
            long v = c.value();
            if (v == 0 || v < value) {
                failure.set("value " + v + " after " + value);
            }
            value = v;
        }
        writer.join();

        assertNull(failure.get(), failure.get());
        assertEquals(last, c.value());
    }

    @Test
    public void testTotalsBeyondTheCapDoNotOverwriteTheOverflowSeries() {
        store = new MetricStore(() -> 2);
        StoredCounter c = counter("id");
        c.add(1, "a");
        c.add(1, "b");
        c.add(5, "c"); // overflow series: 5
        c.setTotal(100, "d"); // a cumulative source past the cap is not kept
        c.setTotal(200, "e");

        Series<CounterCell> over = null;
        for (Series<CounterCell> s : c.series()) {
            if (s.overflow()) {
                over = s;
            }
        }
        assertNotNull(over);
        assertEquals(5, over.cell().value());
        assertEquals(3, AgentDiagnostics.get(AgentDiagnostics.METRIC_OVERFLOWS));

        StoredCall m = (StoredCall) store.declare(
                new MetricDefinition(MetricKind.CALL, "t.gc", "s", null, "gc"), null);
        m.record(10, null, "x");
        m.record(10, null, "y");
        m.record(7, null, "z");
        m.setTotals(50, 5000, "w");

        Series<CallCell> callOver = null;
        for (Series<CallCell> s : m.series()) {
            if (s.overflow()) {
                callOver = s;
            }
        }
        assertNotNull(callOver);
        assertEquals(1, callOver.cell().count());
        assertEquals(7, callOver.cell().sumNanos(), 0.0);
    }
}
