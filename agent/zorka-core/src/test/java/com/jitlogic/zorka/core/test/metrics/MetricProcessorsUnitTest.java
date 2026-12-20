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

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.CounterCell;
import com.jitlogic.zorka.core.metrics.InertMetrics;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredCall;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** The Spy processors of the metrics API on plain record maps, through {@link SpyLib}. */
public class MetricProcessorsUnitTest {

    private final SpyLib spy = new SpyLib(null, null, null, null);
    private final MetricStore store = new MetricStore(() -> 1000);

    private StoredCall call(String... labels) {
        return (StoredCall) store.declare(new MetricDefinition(MetricKind.CALL, "t.duration", "s", null, labels), null);
    }

    private StoredCounter counter(String... labels) {
        return (StoredCounter) store.declare(new MetricDefinition(MetricKind.COUNTER, "t.count", "1", null, labels), null);
    }

    private static Map<String, Object> rec(int stages, Object time, String route) {
        Map<String, Object> r = new HashMap<String, Object>();
        r.put(".STAGES", stages);
        r.put("T", time);
        r.put("ROUTE", route);
        return r;
    }

    private static final int OK = 1 << Spy.ON_RETURN;
    private static final int FAILED = 1 << Spy.ON_ERROR;

    private static CallCell cell(StoredCall m, String errorType, String... labels) {
        for (Series<CallCell> s : m.series()) {
            if (java.util.Arrays.equals(labels, s.labelValues())
                    && (errorType == null ? s.errorType() == null : errorType.equals(s.errorType()))) {
                return s.cell();
            }
        }
        return null;
    }

    @Test
    public void testRecordMarkedThroughTheApiFormIsCountedAsAnError() {
        StoredCall m = call("route");
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        Map<String, Object> r = rec(OK, 10L, "/a");
        spy.markError(r);
        stats.process(r);

        assertEquals(1, cell(m, "_OTHER", "/a").count());
        assertNull(cell(m, null, "/a"));
    }

    @Test
    public void testRecordMarkedByTheMarkErrorProcessorIsCountedAsAnError() {
        StoredCall m = call("route");
        Map<String, Object> r = rec(OK, 10L, "/a");
        spy.markError().process(r);
        spy.callStats(m, "T", "ROUTE").process(r);

        assertEquals(1, cell(m, "_OTHER", "/a").count());
    }

    @Test
    public void testUnmarkedRecordIsNotAnErrorAndUnmarkErrorClearsTheMark() {
        StoredCall m = call("route");
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        stats.process(rec(OK, 10L, "/a"));
        Map<String, Object> r = rec(OK, 20L, "/a");
        spy.markError(r);
        spy.unmarkError(r);
        stats.process(r);

        assertEquals(2, cell(m, null, "/a").count());
        assertNull(cell(m, "_OTHER", "/a"));
    }

    @Test
    public void testMarkErrorFormsSetTheBitsOfTheStages() {
        Map<String, Object> r = rec(OK, 1L, "/a");
        spy.markError(r);
        assertEquals(FAILED, r.get(".STAGES"));
        spy.unmarkError(r);
        assertEquals(OK, r.get(".STAGES"));

        Map<String, Object> bare = new HashMap<String, Object>(); // no .STAGES yet counts as none set
        spy.markError(bare);
        assertEquals(FAILED, bare.get(".STAGES"));
    }

    @Test
    public void testErrorTypeIsTheErrorTypeFieldOfTheRecord() {
        StoredCall m = call("route");
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        Map<String, Object> r = rec(FAILED, 40L, "/a");
        r.put(Spy.ERROR_TYPE, 500);
        stats.process(r);
        stats.process(rec(FAILED, 5L, "/a"));

        assertEquals(1, cell(m, "500", "/a").count());
        assertEquals(40, cell(m, "500", "/a").sumNanos(), 0.0);
        assertEquals(1, cell(m, "_OTHER", "/a").count());
    }

    @Test
    public void testMissingOrWrongTimeSkipsTheUpdateAndReturnsTheRecord() {
        StoredCall m = call("route");
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");

        Map<String, Object> noTime = new HashMap<String, Object>();
        noTime.put(".STAGES", OK);
        noTime.put("ROUTE", "/a");
        assertSame(noTime, stats.process(noTime));
        Map<String, Object> wrong = rec(OK, "12", "/a");
        assertSame(wrong, stats.process(wrong));
        Map<String, Object> nul = rec(OK, null, "/a");
        assertSame(nul, stats.process(nul));

        assertTrue(m.series().isEmpty());
    }

    @Test
    public void testMissingLabelFieldSkipsTheUpdateButNullValueIsAnAbsentLabel() {
        StoredCall m = call("route");
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        Map<String, Object> missing = new HashMap<String, Object>();
        missing.put(".STAGES", OK);
        missing.put("T", 5L);
        assertSame(missing, stats.process(missing));
        assertTrue(m.series().isEmpty());

        stats.process(rec(OK, 5L, null));

        assertEquals(1, cell(m, null, (String) null).count());
    }

    @Test
    public void testLabelValueWhoseToStringThrowsReturnsTheRecordUnchanged() {
        StoredCall m = call("route");
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        Map<String, Object> r = rec(OK, 5L, "/a");
        r.put("ROUTE", new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("no string");
            }
        });
        Map<String, Object> before = new HashMap<String, Object>(r);

        assertSame(r, stats.process(r));
        assertEquals(before, r);
        assertTrue(m.series().isEmpty());
        assertSame(r, spy.count(counter("route"), "ROUTE").process(r));
    }

    @Test
    public void testNullAndInertMetricsGivePassThroughProcessors() {
        Map<String, Object> r = rec(OK, 5L, "/a");
        Map<String, Object> before = new HashMap<String, Object>(r);

        assertSame(r, spy.callStats(null, "T", "ROUTE").process(r));
        assertSame(r, spy.callStats(InertMetrics.INSTANCE, "T", "ROUTE").process(r));
        assertSame(r, spy.callEnter(null).process(r));
        assertSame(r, spy.callEnter(InertMetrics.INSTANCE).process(r));
        assertSame(r, spy.count(null, "ROUTE").process(r));
        assertSame(r, spy.count(InertMetrics.INSTANCE, "ROUTE").process(r));
        assertEquals(before, r);
    }

    @Test
    public void testCountAddsOnePerRecordPerLabelValues() {
        StoredCounter m = counter("route");
        SpyProcessor count = spy.count(m, "ROUTE");
        count.process(rec(OK, 1L, "/a"));
        count.process(rec(OK, 1L, "/a"));
        count.process(rec(OK, 1L, "/b"));

        List<Series<CounterCell>> all = m.series();
        assertEquals(2, all.size());
        assertEquals(2, all.get(0).cell().value());
        assertEquals(1, all.get(1).cell().value());
    }

    @Test
    public void testCallEnterAndStatsGiveThePeakAndTheLongestCall() {
        StoredCall m = call("route");
        SpyProcessor enter = spy.callEnter(m);
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        Map<String, Object> a = rec(OK, 10L, "/a"), b = rec(OK, 70L, "/a"), c = rec(FAILED, 30L, "/b");
        enter.process(a);
        enter.process(b);
        enter.process(c);
        assertEquals(3, m.inFlight());
        stats.process(a);
        stats.process(b);
        stats.process(c);
        store.rollInterval();

        assertEquals(0, m.inFlight());
        assertEquals(3, m.lastIntervalPeak());
        assertEquals(70, cell(m, null, "/a").lastMax());
        assertEquals(30, cell(m, "_OTHER", "/b").lastMax());

        store.rollInterval();

        assertEquals(0, m.lastIntervalPeak());
        assertEquals(0, cell(m, null, "/a").lastMax());
    }

    @Test
    public void testWithoutCallEnterThePeakStaysZeroAndStatsDoNotDecrement() {
        StoredCall m = call("route");
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        stats.process(rec(OK, 10L, "/a"));
        stats.process(rec(OK, 10L, "/a"));
        store.rollInterval();

        assertEquals(0, m.inFlight());
        assertEquals(0, m.lastIntervalPeak());
    }

    @Test
    public void testStatsDecrementsOnlyForRecordsMarkedByItsOwnMetric() {
        StoredCall m = call("route");
        StoredCall other = (StoredCall) store.declare(
                new MetricDefinition(MetricKind.CALL, "o.duration", "s", null, "route"), null);
        Map<String, Object> r = rec(OK, 10L, "/a");
        spy.callEnter(other).process(r);
        spy.callStats(m, "T", "ROUTE").process(r);

        assertEquals(0, m.inFlight());
        assertEquals(1, other.inFlight());
    }

    @Test
    public void testTwoCallEnterOnOneRecordAreEndedByTheirOwnStats() {
        StoredCall m = call("route");
        StoredCall other = (StoredCall) store.declare(
                new MetricDefinition(MetricKind.CALL, "o.duration", "s", null, "route"), null);
        Map<String, Object> r = rec(OK, 10L, "/a");
        spy.callEnter(m).process(r);
        spy.callEnter(other).process(r);
        spy.callStats(m, "T", "ROUTE").process(r);
        spy.callStats(other, "T", "ROUTE").process(r);

        assertEquals(0, m.inFlight());
        assertEquals(0, other.inFlight());
    }

    @Test
    public void testRecordFilteredBetweenCallEnterAndCallStatsLeavesTheCallInFlight() {
        // documented rule (Spy.callEnter): every record callEnter marks must reach callStats
        StoredCall m = call("route");
        SpyProcessor enter = spy.callEnter(m);
        SpyProcessor stats = spy.callStats(m, "T", "ROUTE");
        Map<String, Object> kept = rec(OK, 10L, "/a"), dropped = rec(OK, 10L, "/b");
        enter.process(kept);
        enter.process(dropped);
        stats.process(kept); // a filter in the chain stopped `dropped` before callStats

        assertEquals(1, m.inFlight());
    }
}
