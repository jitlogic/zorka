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

import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricNames;
import org.junit.Test;

import static com.jitlogic.zorka.core.metrics.MetricKind.*;
import static org.junit.Assert.assertEquals;

/** OTel metric names to Prometheus names (separator {@code _}) and to the names of the other outputs ({@code .}). */
public class MetricNamesUnitTest {

    private static void prom(String expected, String name, String unit, MetricKind kind) {
        assertEquals(expected, MetricNames.base(name, unit, kind, '_'));
    }

    private static void dot(String expected, String name, String unit, MetricKind kind) {
        assertEquals(expected, MetricNames.base(name, unit, kind, '.'));
    }

    @Test
    public void testCallMetricInSecondsGetsTheUnitWordAndHistogramSuffixes() {
        String base = MetricNames.base("http.server.request.duration", "s", CALL, '_');
        assertEquals("http_server_request_duration_seconds", base);
        assertEquals("http_server_request_duration_seconds_bucket", MetricNames.sample(base, MetricNames.BUCKET, '_'));
        assertEquals("http_server_request_duration_seconds_count", MetricNames.sample(base, MetricNames.COUNT, '_'));
        assertEquals("http_server_request_duration_seconds_sum", MetricNames.sample(base, MetricNames.SUM, '_'));
    }

    @Test
    public void testCallMetricInMilliseconds() {
        prom("db_query_time_milliseconds", "db.query.time", "ms", CALL);
    }

    @Test
    public void testBytesGauge() {
        prom("jvm_memory_used_bytes", "jvm.memory.used", "By", GAUGE);
    }

    @Test
    public void testAnnotationUnitIsDroppedAndCounterGetsTotal() {
        prom("jvm_class_loaded_total", "jvm.class.loaded", "{class}", COUNTER);
    }

    @Test
    public void testCounterInSecondsGetsUnitWordThenTotal() {
        prom("jvm_cpu_time_seconds_total", "jvm.cpu.time", "s", COUNTER);
    }

    @Test
    public void testDimensionlessGaugeIsARatioButACounterIsNot() {
        prom("jvm_cpu_recent_utilization_ratio", "jvm.cpu.recent_utilization", "1", GAUGE);
        prom("x_size_total", "x.size", "1", COUNTER);
    }

    @Test
    public void testPerUnitGetsPerAndTheSingularWord() {
        prom("x_rate_bytes_per_second", "x.rate", "By/s", GAUGE);
        prom("x_rate_per_second", "x.rate", "{packet}/s", GAUGE);
    }

    @Test
    public void testUnitWordIsNotRepeatedWhenTheNameEndsWithIt() {
        prom("x_seconds", "x.seconds", "s", GAUGE);
        prom("x_total", "x.total", "{item}", COUNTER);
        prom("x_seconds_total", "x.seconds", "s", COUNTER);
    }

    @Test
    public void testOtherCharactersBecomeUnderscores() {
        prom("my_app_hits_total", "my-app.hits", "{hit}", COUNTER);
        prom("x_weird_k_items", "x.weird", "k-items", GAUGE);
    }

    @Test
    public void testLabelNames() {
        assertEquals("http_request_method", MetricNames.label("http.request.method", '_'));
        assertEquals("http.request.method", MetricNames.label("http.request.method", '.'));
    }

    @Test
    public void testDotSeparatorKeepsDots() {
        String base = MetricNames.base("http.server.request.duration", "s", CALL, '.');
        assertEquals("http.server.request.duration.seconds", base);
        assertEquals("http.server.request.duration.seconds.count", MetricNames.sample(base, MetricNames.COUNT, '.'));
        assertEquals("http.server.request.duration.seconds.sum", MetricNames.sample(base, MetricNames.SUM, '.'));
        dot("jvm.memory.used.bytes", "jvm.memory.used", "By", GAUGE);
        dot("jvm.class.loaded.total", "jvm.class.loaded", "{class}", COUNTER);
        dot("jvm.cpu.time.seconds.total", "jvm.cpu.time", "s", COUNTER);
        dot("jvm.cpu.recent_utilization.ratio", "jvm.cpu.recent_utilization", "1", GAUGE);
        dot("x.size.total", "x.size", "1", COUNTER);
        dot("x.rate.bytes_per_second", "x.rate", "By/s", GAUGE);
        dot("x.seconds", "x.seconds", "s", GAUGE);
    }

    @Test
    public void testNoSuffixGivesTheBaseName() {
        assertEquals("jvm_memory_used_bytes", MetricNames.sample("jvm_memory_used_bytes", null, '_'));
    }
}
