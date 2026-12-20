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
package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.core.integ.AbstractMetricPushOutput;
import com.jitlogic.zorka.core.integ.PrometheusPushOutput;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricNames;
import com.jitlogic.zorka.core.metrics.OtelSample;
import com.jitlogic.zorka.core.perfmon.PerfAttrFilter;
import com.jitlogic.zorka.core.perfmon.PerfSampleFilter;
import com.jitlogic.zorka.core.test.support.TestStringOutput;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.*;

/** Prometheus text of declared-metric samples (hand-built as the collector emits them) and of legacy samples. */
public class PrometheusPushOutputUnitTest {

    static final MetricDefinition CALL = new MetricDefinition(MetricKind.CALL, "fixture.request.duration", "s",
            "fixture.calls", "http.route", "http.request.method");
    static final MetricDefinition HITS = new MetricDefinition(MetricKind.COUNTER, "fixture.request.count", "1",
            null, "http.route");
    static final MetricDefinition LEVEL = new MetricDefinition(MetricKind.GAUGE, "fixture.queue.depth", "{item}",
            null);

    static LinkedHashMap<String, Object> attrs(String... kv) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    /** The samples of one call series: one bucket ({@code +Inf}), count, sum in seconds. */
    static List<PerfSample> call(LinkedHashMap<String, Object> attrs, long count, double sum) {
        return Arrays.<PerfSample>asList(
                new OtelSample(CALL, attrs, MetricNames.BUCKET, Double.POSITIVE_INFINITY, count),
                new OtelSample(CALL, attrs, MetricNames.COUNT, null, count),
                new OtelSample(CALL, attrs, MetricNames.SUM, null, sum));
    }

    /** Fixture metrics: two call series (one with an error type), the counter and the gauge. */
    static List<PerfSample> fixture() {
        List<PerfSample> s = new ArrayList<PerfSample>();
        s.addAll(call(attrs("http.route", "/a", "http.request.method", "GET"), 2, 0.0035));
        s.addAll(call(attrs("http.route", "/a", "http.request.method", "GET", "error.type", "500"), 1, 0.0004));
        s.add(new OtelSample(HITS, attrs("http.route", "/a"), null, null, 3L));
        s.add(new OtelSample(LEVEL, attrs(), null, null, 7.0));
        return s;
    }

    static PerfRecord record(List<PerfSample> samples) {
        return new PerfRecord(1L, 1, "OTEL_METRICS", samples);
    }

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new TreeMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static String render(Map<String, String> config, Map<String, String> constAttrs, List<String> attrExclude,
                                 Map<String, String> filterExclude, List<PerfSample> samples) {
        SymbolRegistry symbols = new SymbolRegistry();
        TestStringOutput out = new TestStringOutput();
        AbstractMetricPushOutput p = new PrometheusPushOutput(symbols, config, constAttrs,
                new PerfAttrFilter(symbols, constAttrs, null, attrExclude),
                new PerfSampleFilter(symbols, map(), filterExclude), out);
        p.submit(record(samples));
        return out.getResults().isEmpty() ? "" : out.getResults().get(0);
    }

    private static String render(List<PerfSample> samples) {
        return render(map(), null, null, map(), samples);
    }

    private static List<String> lines(String text) {
        return Arrays.asList(text.split("\n"));
    }

    @Test
    public void testCallMetricIsOneHistogramWithBucketCountAndSumPerSeries() {
        List<String> l = lines(render(fixture()));
        assertEquals(Arrays.asList(
                "# TYPE fixture_request_duration_seconds histogram",
                "fixture_request_duration_seconds_bucket{http_route=\"/a\",http_request_method=\"GET\",le=\"+Inf\"} 2",
                "fixture_request_duration_seconds_count{http_route=\"/a\",http_request_method=\"GET\"} 2",
                "fixture_request_duration_seconds_sum{http_route=\"/a\",http_request_method=\"GET\"} 0.0035",
                "fixture_request_duration_seconds_bucket{http_route=\"/a\",http_request_method=\"GET\",error_type=\"500\",le=\"+Inf\"} 1",
                "fixture_request_duration_seconds_count{http_route=\"/a\",http_request_method=\"GET\",error_type=\"500\"} 1",
                "fixture_request_duration_seconds_sum{http_route=\"/a\",http_request_method=\"GET\",error_type=\"500\"} 4.0E-4",
                "# TYPE fixture_request_count_total counter",
                "fixture_request_count_total{http_route=\"/a\"} 3",
                "# TYPE fixture_queue_depth gauge",
                "fixture_queue_depth 7.0"), l);
    }

    @Test
    public void testFiniteBucketBoundsAreWrittenAsNumbers() {
        LinkedHashMap<String, Object> a = attrs("http.route", "/a", "http.request.method", "GET");
        String text = render(Arrays.<PerfSample>asList(new OtelSample(CALL, a, MetricNames.BUCKET, 0.25, 1L)));
        assertTrue(text, text.contains(",le=\"0.25\"} 1"));
    }

    @Test
    public void testOverflowSeriesHasOnlyTheOverflowLabel() {
        List<PerfSample> s = new ArrayList<PerfSample>(call(attrs("http.route", "/a", "http.request.method", "GET"), 1, 0.1));
        s.addAll(call(attrs("otel.metric.overflow", "true"), 4, 0.4));
        String text = render(s);
        assertTrue(text, text.contains("fixture_request_duration_seconds_count{otel_metric_overflow=\"true\"} 4\n"));
        assertEquals(1, text.split("# TYPE").length - 1);
    }

    @Test
    public void testConstantAttributesComeFirstAndPrefixIsInTypeAndNames() {
        String text = render(map("prefix", "app"), map("host", "h1"), null, map(),
                Arrays.<PerfSample>asList(new OtelSample(HITS, attrs("http.route", "/a"), null, null, 3L)));
        assertEquals("# TYPE app_fixture_request_count_total counter\n"
                + "app_fixture_request_count_total{host=\"h1\",http_route=\"/a\"} 3\n", text);
    }

    @Test
    public void testAttributeExcludeAppliesToOtelAttributeNames() {
        String text = render(map(), null, Arrays.asList("http.request.method"), map(), fixture());
        assertTrue(text, text.contains("fixture_request_duration_seconds_count{http_route=\"/a\"} 2"));
        assertFalse(text, text.contains("http_request_method"));
    }

    @Test
    public void testSampleFilterOnDomainOtelDropsOneMetricAndKeepsTheOthers() {
        String text = render(map(), null, null, map("x", "otel:fixture.request.duration,*"), fixture());
        assertFalse(text, text.contains("fixture_request_duration"));
        assertTrue(text, text.contains("# TYPE fixture_request_count_total counter"));
        assertTrue(text, text.contains("# TYPE fixture_queue_depth gauge"));
    }

    @Test
    public void testLabelValuesAreEscapedPerTheTextFormat() {
        String v = "a\"b\\c\nd";
        String otel = render(Arrays.<PerfSample>asList(new OtelSample(HITS, attrs("http.route", v), null, null, 1L)));
        assertTrue(otel, otel.contains("{http_route=\"a\\\"b\\\\c\\nd\"} 1"));

        MetricTemplate mt = new MetricTemplate("test", "legacy.metric", "Legacy", "calls", "counter");
        Map<String, Object> la = new TreeMap<String, Object>();
        la.put("name", v);
        Metric m = new Metric(mt, "legacy.metric", "Legacy", "test", la);
        PerfSample ps = new PerfSample(0, 1L);
        ps.setMetric(m);
        String legacy = render(Arrays.asList(ps));
        assertTrue(legacy, legacy.contains("legacy_metric_calls{name=\"a\\\"b\\\\c\\nd\"} 1"));
    }

    /** A legacy sample as the perfmon scanners emit it: its template, the metric with its attributes, the value. */
    private static PerfSample legacy(String type, String name, String units, Map<String, Object> attrs, Number value) {
        MetricTemplate mt = new MetricTemplate("test", name, "Legacy", units, type);
        PerfSample ps = new PerfSample(0, value);
        ps.setMetric(new Metric(mt, name, "Legacy", "test", attrs));
        return ps;
    }

    @Test
    public void testLegacySampleWithoutAttributesHasNoBraceAndTypeNameIsTheSampleName() {
        String text = render(map("prefix", "app"), null, null, map(),
                Arrays.asList(legacy("counter", "legacy.metric", "calls", new TreeMap<String, Object>(), 1L)));
        assertEquals("# HELP app_legacy_metric_calls Legacy\n"
                + "# TYPE app_legacy_metric_calls counter\n"
                + "app_legacy_metric_calls 1\n", text);
    }

    @Test
    public void testLegacySummaryWithoutAttributesHasOneTypeLineNamedLikeItsSamples() {
        String text = render(map("prefix", "app"), null, null, map(), Arrays.asList(
                legacy("summary/count", "legacy.latency", "s", new TreeMap<String, Object>(), 2L),
                legacy("summary/sum", "legacy.latency", "s", new TreeMap<String, Object>(), 0.5)));
        assertEquals("# HELP app_legacy_latency_s Legacy\n"
                + "# TYPE app_legacy_latency_s summary\n"
                + "app_legacy_latency_s_count 2\n"
                + "app_legacy_latency_s_sum 0.5\n", text);
    }
}
