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

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.Metric;
import com.jitlogic.zorka.common.tracedata.MetricTemplate;
import com.jitlogic.zorka.common.tracedata.PerfSample;
import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.core.integ.AbstractMetricPushOutput;
import com.jitlogic.zorka.core.integ.GraphitePushOutput;
import com.jitlogic.zorka.core.integ.InfluxPushOutput;
import com.jitlogic.zorka.core.integ.OpenTsdbPushOutput;
import com.jitlogic.zorka.core.perfmon.PerfAttrFilter;
import com.jitlogic.zorka.core.perfmon.PerfSampleFilter;
import com.jitlogic.zorka.core.test.support.TestStringOutput;
import org.junit.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

import static com.jitlogic.zorka.core.test.integ.PrometheusPushOutputUnitTest.*;
import static org.junit.Assert.*;

/**
 * Declared-metric samples through the InfluxDB, OpenTSDB and Graphite outputs: count and sum only, dotted names.
 * Also legacy samples through OpenTSDB, with and without attributes: the JSON stays valid.
 */
public class OtelPushOutputsUnitTest {

    private interface Factory {
        AbstractMetricPushOutput make(SymbolRegistry s, Map<String, String> config, PerfAttrFilter af,
                                      PerfSampleFilter sf, ZorkaSubmitter<PerfTextChunk> out);
    }

    private static String render(Factory f) {
        SymbolRegistry symbols = new SymbolRegistry();
        TestStringOutput out = new TestStringOutput();
        AbstractMetricPushOutput p = f.make(symbols, map(), new PerfAttrFilter(symbols, null, null, null),
                new PerfSampleFilter(symbols, map(), map()), out);
        p.submit(record(fixture()));
        assertEquals(1, out.getResults().size());
        return out.getResults().get(0);
    }

    private static void checkDotted(String text) {
        assertTrue(text, text.contains("fixture.request.duration.seconds.count"));
        assertTrue(text, text.contains("fixture.request.duration.seconds.sum"));
        assertTrue(text, text.contains("fixture.request.count.total"));
        assertTrue(text, text.contains("fixture.queue.depth"));
        assertTrue(text, text.contains("http.route"));
        assertTrue(text, text.contains("http.request.method"));
        assertFalse(text, text.contains("bucket"));
        assertFalse(text, text.contains("le="));
        assertFalse(text, text.contains("TYPE"));
    }

    @Test
    public void testInflux() {
        String text = render((s, c, af, sf, o) -> new InfluxPushOutput(s, c, null, af, sf, o));
        checkDotted(text);
        assertTrue(text, text.contains("fixture.request.duration.seconds.count,http.route=_a,http.request.method=GET value=2 "));
        assertTrue(text, text.contains("fixture.queue.depth value=7.0 "));
    }

    @Test
    public void testOpenTsdb() {
        String text = render((s, c, af, sf, o) -> new OpenTsdbPushOutput(s, c, null, af, sf, o));
        checkDotted(text);
        assertTrue(text, text.contains("{\"metric\":\"fixture.request.duration.seconds.sum\",\"tags\":{"
                + "\"http.route\":\"/a\",\"http.request.method\":\"GET\"},\"value\":0.0035,"));
        assertTrue(text, text.contains("{\"metric\":\"fixture.queue.depth\",\"value\":7.0,\"timestamp\":"));
    }

    @Test
    public void testOpenTsdbLegacySamplesKeepValidJsonWithAndWithoutAttributes() {
        SymbolRegistry symbols = new SymbolRegistry();
        TestStringOutput out = new TestStringOutput();
        MetricTemplate mt = new MetricTemplate("test", "legacy.metric", "Legacy", "calls", "counter");
        PerfSample bare = new PerfSample(0, 1L);
        bare.setMetric(new Metric(mt, "legacy.metric", "Legacy", "test", new TreeMap<String, Object>()));
        Map<String, Object> tagged = new TreeMap<String, Object>();
        tagged.put("name", "x");
        PerfSample withAttrs = new PerfSample(0, 2L);
        withAttrs.setMetric(new Metric(mt, "legacy.metric", "Legacy", "test", tagged));

        AbstractMetricPushOutput p = new OpenTsdbPushOutput(symbols, map(), null,
                new PerfAttrFilter(symbols, null, null, null), new PerfSampleFilter(symbols, map(), map()), out);
        p.submit(record(Arrays.asList(bare, withAttrs)));

        assertEquals(1, out.getResults().size());
        String text = out.getResults().get(0);
        assertTrue(text, text.matches("\\[\\{\"metric\":\"legacy\\.metric\\.calls\",\"value\":1,\"timestamp\":\\d+\\},"
                + "\\{\"metric\":\"legacy\\.metric\\.calls\",\"tags\":\\{\"name\":\"x\"\\},\"value\":2,\"timestamp\":\\d+\\}\\]"));
    }

    @Test
    public void testGraphite() {
        String text = render((s, c, af, sf, o) -> new GraphitePushOutput(s, c, null, af, sf, o));
        checkDotted(text);
        assertTrue(text, text.contains("fixture.request.duration.seconds.count;http.route=_a;http.request.method=GET 2 "));
    }
}
