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
package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.PerfRecord;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.metrics.StoredCall;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.modules.MetricTestModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.MBeanServerBuilder;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Declared metrics of the fixture Module {@code test/metrics} exported by the collector through Module
 * {@code metrics}: the Prometheus text at {@code /metrics} (an {@link HttpTextEndpoint} fed by a Prometheus output
 * the test adds, as the Module does with {@code zorka.http} on), after one scheduler cycle.
 */
public class MetricsExportUnitTest {

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;
    private HttpTextEndpoint endpoint;

    @Before
    public void installScheduler() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
    }

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.metrics()).tracer(true)
            .modules("test/metrics", "metrics")
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("zorka.mbs.autoregister", "no")
            .prop("metrics.attr.exclude", "host")
            .prop("metrics.filter.exclude.diag", "*:type=ZorkaStats,name=Diagnostic,*");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        assertEquals(0, f.configErrors());

        ZorkaLib zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        f.agent().getTracerLib().output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr,
            perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"), zorka.listCfg("metrics.attr.exclude")),
            perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"), zorka.mapCfg("metrics.filter.exclude")),
            endpoint));
    }

    private static Map<String, Object> rec(long nanos, String route, String method) {
        Map<String, Object> r = new HashMap<String, Object>();
        r.put("T", nanos);
        r.put("ROUTE", route);
        r.put("METHOD", method);
        return r;
    }

    /** 2 calls on {@code /a} (1 ms, 2.5 ms), 1 failed with error type 500 (0.4 ms), one counted hit. */
    private void fixtureCalls() {
        f.run("FX_CALLS", rec(1000000L, "/a", "GET"), Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        f.run("FX_CALLS", rec(2500000L, "/a", "GET"), Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        Map<String, Object> failed = rec(400000L, "/a", "GET");
        failed.put(Spy.ERROR_TYPE, "500");
        f.run("FX_CALLS", failed, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
        f.run("FX_COUNT", rec(1L, "/a", "GET"), Spy.ON_SUBMIT);
    }

    private List<String> scrape() {
        String text = endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString();
        List<String> lines = new ArrayList<String>();
        for (String l : text.split("\n")) {
            if (!l.isEmpty()) {
                lines.add(l);
            }
        }
        return lines;
    }

    private static List<String> starting(List<String> lines, String prefix) {
        List<String> res = new ArrayList<String>();
        for (String l : lines) {
            if (l.startsWith(prefix)) {
                res.add(l);
            }
        }
        return res;
    }

    private static double value(String line) {
        return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
    }

    private static long sumOf(List<String> lines) {
        long n = 0;
        for (String l : lines) {
            n += (long) value(l);
        }
        return n;
    }

    @Test
    public void testFixtureCallsGiveOneHistogramWithBucketCountSumAndErrorSeries() {
        start();
        fixtureCalls();
        taskScheduler.runCycle("*");
        List<String> l = scrape();

        assertEquals(l.toString(), 1, starting(l, "# TYPE fixture_request_duration_seconds histogram").size());
        String labels = "{http_route=\"/a\",http_request_method=\"GET\"";
        assertTrue(l.toString(), l.contains("fixture_request_duration_seconds_bucket" + labels + ",le=\"+Inf\"} 2"));
        assertTrue(l.toString(), l.contains("fixture_request_duration_seconds_count" + labels + "} 2"));
        List<String> sum = starting(l, "fixture_request_duration_seconds_sum" + labels + "}");
        assertEquals(1, sum.size());
        assertEquals(0.0035, value(sum.get(0)), 1e-9);
        assertTrue(l.toString(), l.contains(
            "fixture_request_duration_seconds_count" + labels + ",error_type=\"500\"} 1"));
        assertEquals(3, sumOf(starting(l, "fixture_request_duration_seconds_count")));

        assertTrue(l.toString(), l.contains("# TYPE fixture_request_count_total counter"));
        assertTrue(l.toString(), l.contains("fixture_request_count_total{http_route=\"/a\"} 1"));
        assertTrue(l.toString(), l.contains("# TYPE fixture_queue_depth gauge"));
        assertTrue(l.toString(), l.contains("fixture_queue_depth " + MetricTestModules.LEVEL));
    }

    @Test
    public void testSeriesPastTheCapAreRenderedAsOneOverflowSeries() {
        start("metrics.series.max", "10");
        for (int i = 0; i < 11; i++) {
            f.run("FX_CALLS", rec(1000L, "/r" + i, "GET"), Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        }
        taskScheduler.runCycle("*");
        List<String> counts = starting(scrape(), "fixture_request_duration_seconds_count");

        assertEquals(10, starting(counts, "fixture_request_duration_seconds_count{http_route=").size());
        assertEquals(counts.toString(), 1,
            starting(counts, "fixture_request_duration_seconds_count{otel_metric_overflow=\"true\"} ").size());
        assertEquals(11, counts.size());
        assertEquals(11, sumOf(counts));
    }

    @Test
    public void testDisabledGroupExportsNoFixtureSeries() {
        start("fixture.metrics.instrument", "no");
        taskScheduler.runCycle("*");
        for (String l : scrape()) {
            assertFalse(l, l.contains("fixture_"));
        }
    }

    @Test
    public void testEnabledGroupExportsFixtureSeries() {
        start("fixture.metrics.instrument", "yes");
        taskScheduler.runCycle("*");
        assertFalse(starting(scrape(), "fixture_").isEmpty());
    }

    @Test
    public void testZorkaStatsCarryOnlyTheLegacyStatistic() {
        start();
        fixtureCalls();
        taskScheduler.runCycle("*");
        List<String> stats = starting(scrape(), "zorka_stats");

        assertFalse(stats.isEmpty());
        boolean fixtureStats = false;
        for (String l : stats) {
            fixtureStats |= l.contains("name=\"FixtureStats\"");
            assertFalse(l, l.contains("/a"));
            assertFalse(l, l.contains("fixture.request") || l.contains("fixture_request"));
        }
        assertTrue(stats.toString(), fixtureStats);
    }

    @Test
    public void testSampleFilterOnDomainOtelRemovesOneMetric() {
        start("metrics.filter.exclude.otel", "otel:" + MetricTestModules.CALL + ",*");
        fixtureCalls();
        taskScheduler.runCycle("*");
        List<String> l = scrape();

        assertTrue(l.toString(), starting(l, "fixture_request_duration").isEmpty());
        assertTrue(l.toString(), starting(l, "# TYPE fixture_request_duration").isEmpty());
        assertFalse(starting(l, "fixture_request_count_total").isEmpty());
        assertFalse(starting(l, "fixture_queue_depth").isEmpty());
    }

    @Test
    public void testThrowingObserverDoesNotStopTheExport() {
        start();
        f.agent().getMetricStore().onCollect(() -> {
            throw new IllegalStateException("observer failure");
        });
        fixtureCalls();
        taskScheduler.runCycle("*");

        assertEquals(3, sumOf(starting(scrape(), "fixture_request_duration_seconds_count")));
    }

    @Test
    public void testWithMetricsOffACycleRunsObserversAndRollsButExportsNothing() {
        f = InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.metrics()).tracer(true)
            .modules("test/metrics", "metrics").prop("metrics", "no").start();
        final List<SymbolicRecord> records = new ArrayList<SymbolicRecord>();
        f.agent().getTracerLib().output(r -> records.add(r));
        f.run("FX_CALLS", rec(1000L, "/a", "GET"), Spy.ON_ENTER); // in flight over the cycle

        taskScheduler.runCycle("*");

        assertEquals(1, f.module(MetricTestModules.Declaring.class).observed.get());
        assertEquals(1, ((StoredCall) f.agent().getMetricStore().find(MetricTestModules.CALL)).lastIntervalPeak());
        for (SymbolicRecord r : records) {
            assertFalse(r instanceof PerfRecord && "OTEL_METRICS".equals(((PerfRecord) r).getLabel()));
        }
    }
}
