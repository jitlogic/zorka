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
package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.perfmon.PerfAttrFilter;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.perfmon.PerfSampleFilter;
import com.jitlogic.zorka.core.test.support.TestStringOutput;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.MBeanServerBuilder;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Metrics push outputs over what Module {@code metrics} schedules:
 * one scheduler cycle sends the JVM metrics that Module {@code metrics} declares to the output. With the fixture Module
 * {@code test/metrics} the cycle also pushes its declared metrics.
 */
public class MetricsPushUnitTest {

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;

    private ZorkaLib zorka;
    private PerfMonLib perfmon;
    private TracerLib tracer;
    private Map<String, String> cattr;
    private PerfAttrFilter attrFilter;
    private PerfSampleFilter sampleFilter;
    private TestStringOutput httpOutput;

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
        start(InstrumentFixture.builder().modules("metrics"), props);
    }

    /** Starts with the fixture Module {@code test/metrics} as well. */
    private void startWithFixture() {
        start(InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.metrics()).tracer(true)
            .modules("test/metrics", "metrics"));
    }

    private void start(InstrumentFixture.Builder b, String... props) {
        b
            .prop("metrics", "yes")
            .prop("zorka.mbs.autoregister", "no")
            .prop("metrics.attr.const.host", "myhost")
            .prop("metrics.attr.const.app", "myapp")
            .prop("metrics.filter.exclude.diag", "*:type=ZorkaStats,name=Diagnostic,*")
            .prop("metrics.attr.exclude", "type");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        assertNotNull("Module metrics should be created", f.module(MetricsModule.class));
        assertEquals(0, f.configErrors());

        zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        perfmon = f.agent().getPerfMonLib();
        tracer = f.agent().getTracerLib();
        cattr = zorka.mapCfg("metrics.attr.set");
        attrFilter = perfmon.attrFilter(cattr,
            zorka.listCfg("metrics.attr.include"),
            zorka.listCfg("metrics.attr.exclude"));
        sampleFilter = perfmon.sampleFilter(
            zorka.mapCfg("metrics.filter.include"),
            zorka.mapCfg("metrics.filter.exclude"));
        httpOutput = new TestStringOutput();
    }

    @Test
    public void testSingleInfluxCycleWithJvmMetrics() {
        start();
        tracer.output(perfmon.influxPushOutput(zorka.mapCfg("influxdb"), cattr, attrFilter, sampleFilter, httpOutput));
        taskScheduler.runCycle("*");

        assertEquals("One push of metrics should be visible.", 1, httpOutput.getResults().size());
        checkJvmMetrics(httpOutput.getResults().get(0));
    }

    @Test
    public void testSingleOpenTsdbCycleWithJvmMetrics() {
        start("opentsdb.chunk.size", "256");
        tracer.output(perfmon.tsdbPushOutput(zorka.mapCfg("opentsdb"), cattr, attrFilter, sampleFilter, httpOutput));
        taskScheduler.runCycle("*");

        assertTrue("Metrics should be pushed.", httpOutput.getResults().size() > 0);
        checkJvmMetrics(String.join("\n", httpOutput.getResults()));
    }

    @Test
    public void testSingleGraphiteCycleWithJvmMetrics() {
        start("opentsdb.chunk.size", "256");
        tracer.output(perfmon.graphitePushOutput(zorka.mapCfg("graphite"), cattr, attrFilter, sampleFilter,
            httpOutput));
        taskScheduler.runCycle("*");

        assertTrue("Metrics should be pushed.", httpOutput.getResults().size() > 0);
        checkJvmMetrics(String.join("\n", httpOutput.getResults()));
    }

    @Test
    public void testSinglePrometheusPushCycleWithJvmMetrics() {
        start();
        tracer.output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus.push"), cattr, attrFilter, sampleFilter,
            httpOutput));
        taskScheduler.runCycle("*");

        assertEquals("One push of metrics should be visible.", 1, httpOutput.getResults().size());
        String s = httpOutput.getResults().get(0);
        assertFalse("Does not substitute macros", s.contains("${ATTR.name}"));
        assertFalse("Summary type should render properly", s.contains("summary/count"));
        assertTrue(s, s.contains("process_uptime_seconds"));
        assertTrue(s, s.contains("jvm_thread_count"));
    }

    /** Module {@code metrics} declares the JVM metrics itself: the cycle pushes them whatever other Modules run. */
    private static void checkJvmMetrics(String text) {
        assertTrue(text, text.contains("process.uptime"));
        assertTrue(text, text.contains("jvm.thread.count"));
    }

    private interface PushOutput {
        ZorkaSubmitter<SymbolicRecord> make();
    }

    /** One push cycle after 2 successful and 1 failed fixture call: all text the output sent. */
    private String pushFixture(PushOutput output) {
        startWithFixture();
        tracer.output(output.make());
        for (int i = 0; i < 3; i++) {
            Map<String, Object> r = new HashMap<String, Object>();
            r.put("T", 1000000L * (i + 1));
            r.put("ROUTE", "/a");
            r.put("METHOD", "GET");
            if (i == 2) {
                r.put(Spy.ERROR_TYPE, "500");
            }
            f.run("FX_CALLS", r, Spy.ON_ENTER, i == 2 ? Spy.ON_ERROR : Spy.ON_RETURN, Spy.ON_SUBMIT);
        }
        taskScheduler.runCycle("*");
        return String.join("\n", httpOutput.getResults());
    }

    private static void checkFixtureCountAndSum(String text) {
        assertTrue(text, text.contains("fixture.request.duration.seconds.count"));
        assertTrue(text, text.contains("fixture.request.duration.seconds.sum"));
        assertTrue(text, text.contains("http.route"));
        assertTrue(text, text.contains("http.request.method"));
        assertTrue(text, text.contains("error.type"));
        assertFalse(text, text.contains("bucket"));
    }

    @Test
    public void testInfluxCycleWithDeclaredMetrics() {
        checkFixtureCountAndSum(pushFixture(() ->
            perfmon.influxPushOutput(zorka.mapCfg("influxdb"), cattr, attrFilter, sampleFilter, httpOutput)));
    }

    @Test
    public void testOpenTsdbCycleWithDeclaredMetrics() {
        checkFixtureCountAndSum(pushFixture(() ->
            perfmon.tsdbPushOutput(zorka.mapCfg("opentsdb"), cattr, attrFilter, sampleFilter, httpOutput)));
    }

    @Test
    public void testGraphiteCycleWithDeclaredMetrics() {
        checkFixtureCountAndSum(pushFixture(() ->
            perfmon.graphitePushOutput(zorka.mapCfg("graphite"), cattr, attrFilter, sampleFilter, httpOutput)));
    }
}
