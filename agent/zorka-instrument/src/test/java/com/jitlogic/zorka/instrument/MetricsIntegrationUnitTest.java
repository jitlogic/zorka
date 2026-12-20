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
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.perfmon.PerfAttrFilter;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.perfmon.PerfSampleFilter;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.test.support.TestStringOutput;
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
 * The metrics API end to end: the same fixture records seen through {@code /metrics}, a push output (Graphite) and
 * the Zabbix family keys agree.
 */
public class MetricsIntegrationUnitTest {

    private static final long MS = 1000000L;
    private static final String PROM = "fixture_request_duration_seconds";
    private static final String GRAPHITE = "fixture.request.duration.seconds";

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;
    private HttpTextEndpoint endpoint;
    private TestStringOutput graphite;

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

    private void start(String... modules) {
        f = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.metrics())
            .extension(MetricTestModules.EXT, MetricTestModules.extCatalog())
            .tracer(true)
            .modules(modules)
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("zorka.mbs.autoregister", "no")
            .prop("metrics.filter.exclude.diag", "*:type=ZorkaStats,name=Diagnostic,*")
            .start();

        ZorkaLib zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        TracerLib tracer = f.agent().getTracerLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        PerfAttrFilter attrFilter = perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"),
            zorka.listCfg("metrics.attr.exclude"));
        PerfSampleFilter sampleFilter = perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"),
            zorka.mapCfg("metrics.filter.exclude"));
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        tracer.output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr, attrFilter, sampleFilter,
            endpoint));
        graphite = new TestStringOutput();
        tracer.output(perfmon.graphitePushOutput(zorka.mapCfg("graphite"), cattr, attrFilter, sampleFilter, graphite));
    }

    private static Map<String, Object> rec(long nanos, String route, String method) {
        Map<String, Object> r = new HashMap<String, Object>();
        r.put("T", nanos);
        r.put("ROUTE", route);
        r.put("METHOD", method);
        return r;
    }

    private void call(long nanos, String route, String method, String errorType) {
        Map<String, Object> r = rec(nanos, route, method);
        if (errorType != null) {
            r.put(Spy.ERROR_TYPE, errorType);
        }
        f.run("FX_CALLS", r, Spy.ON_ENTER, errorType != null ? Spy.ON_ERROR : Spy.ON_RETURN, Spy.ON_SUBMIT);
    }

    private List<String> prometheus() {
        List<String> lines = new ArrayList<String>();
        for (String l : endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString().split("\n")) {
            if (!l.isEmpty() && !l.startsWith("#")) {
                lines.add(l);
            }
        }
        return lines;
    }

    private List<String> graphite() {
        List<String> lines = new ArrayList<String>();
        for (String chunk : graphite.getResults()) {
            for (String l : chunk.split("\n")) {
                if (!l.isEmpty()) {
                    lines.add(l);
                }
            }
        }
        return lines;
    }

    /** Value (last space-separated token) of a Prometheus line. */
    private static double promValue(String line) {
        return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
    }

    /** Value (second space-separated token: name value timestamp) of a Graphite line. */
    private static double graphiteValue(String line) {
        return Double.parseDouble(line.split(" ")[1]);
    }

    /** Sum of the Prometheus samples {@code name{...}}; errorsOnly: those with an {@code error_type} label. */
    private static double promSum(List<String> lines, String name, boolean errorsOnly) {
        double sum = 0;
        int n = 0;
        for (String l : lines) {
            if (l.startsWith(name + "{") && (!errorsOnly || l.contains("error_type=\""))) {
                sum += promValue(l);
                n++;
            }
        }
        assertTrue(name + " in " + lines, n > 0);
        return sum;
    }

    /** Sum of the Graphite samples {@code name;...}; errorsOnly: those tagged {@code error.type}. */
    private static double graphiteSum(List<String> lines, String name, boolean errorsOnly) {
        double sum = 0;
        int n = 0;
        for (String l : lines) {
            String path = l.split("[; ]")[0];
            if ((path.equals(name) || path.endsWith("." + name)) && (!errorsOnly || l.contains(";error.type="))) {
                sum += graphiteValue(l);
                n++;
            }
        }
        assertTrue(name + " in " + lines, n > 0);
        return sum;
    }

    @Test
    public void testPrometheusGraphiteAndZabbixAgree() {
        start("test/metrics", "metrics");
        assertEquals(0, f.configErrors());
        call(10 * MS, "/a", "GET", null);
        call(25 * MS, "/a", "GET", null);
        call(4 * MS, "/a", "GET", "500");
        call(7 * MS, "/b", "POST", null);
        call(3 * MS, "/b", "POST", "IOException");
        taskScheduler.runCycle("*");

        List<String> prom = prometheus();
        List<String> gr = graphite();
        long calls = (Long) f.zabbix("fixture.calls.calls[]");
        long errors = (Long) f.zabbix("fixture.calls.errors[]");
        long timeMs = (Long) f.zabbix("fixture.calls.time[]");
        assertEquals(5, calls);
        assertEquals(2, errors);
        assertEquals(49, timeMs);

        assertEquals(calls, promSum(prom, PROM + "_count", false), 0.0);
        assertEquals(errors, promSum(prom, PROM + "_count", true), 0.0);
        assertEquals(timeMs, promSum(prom, PROM + "_sum", false) * 1000, 1.0);

        assertEquals(calls, graphiteSum(gr, GRAPHITE + ".count", false), 0.0);
        assertEquals(errors, graphiteSum(gr, GRAPHITE + ".count", true), 0.0);
        assertEquals(timeMs, graphiteSum(gr, GRAPHITE + ".sum", false) * 1000, 1.0);

        // one label set: the series of each error type summed
        double a = 0;
        for (String l : prom) {
            if (l.startsWith(PROM + "_count{http_route=\"/a\",http_request_method=\"GET\"")) {
                a += promValue(l);
            }
        }
        assertEquals(3, a, 0.0);
        assertEquals(3L, f.zabbix("fixture.calls.calls[/a,GET]"));
    }

    @Test
    public void testExtensionFamilyWithoutPrefixIsStillExported() {
        start("fixext/calls", "metrics");
        assertEquals(1, f.configErrors());
        f.module(MetricTestModules.ExtCalls.class).calls.record(5 * MS, null, "/x");
        taskScheduler.runCycle("*");

        assertTrue(prometheus().contains("fixture_ext_duration_seconds_count{http_route=\"/x\"} 1"));
        assertNull(f.agent().getZabbixKeyRegistry().lookup(MetricTestModules.EXT_FAMILY + ".calls"));
    }
}
