/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.tracedata.PerfRecord;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** What the Module {@code metrics} does with and without a native output and an application that takes the metrics. */
public class MetricsExpectedUnitTest {

    private static final String JVM_METRIC = "jvm.class.count";

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;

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

    private boolean jvmMetrics() {
        return f.agent().getMetricStore().find(JVM_METRIC) != null;
    }

    /** @return the number of tasks that scan the Zorka statistics */
    private int scanners() {
        MetricsModule m = f.module(MetricsModule.class);
        return m != null ? m.tasks().size() : 0;
    }

    /** @return whether a cycle of the collector gives the outputs of the tracer a record of the declared metrics */
    private boolean exports() {
        final List<SymbolicRecord> records = new ArrayList<SymbolicRecord>();
        f.agent().getTracerLib().output(r -> records.add(r));
        taskScheduler.runCycle("*");
        return records.stream()
                .anyMatch(r -> r instanceof PerfRecord && "OTEL_METRICS".equals(((PerfRecord) r).getLabel()));
    }

    @Test
    public void standaloneWithMetricsOnExportsAndScansAlsoWithoutANativeOutput() {
        f = InstrumentFixture.builder().modules("metrics").prop("metrics", "yes").start();

        assertTrue(jvmMetrics());
        assertEquals(1, scanners());
        assertTrue(exports());
    }

    @Test
    public void expectedMetricsAloneGiveTheJvmMetricsWithoutExportAndScanner() {
        f = InstrumentFixture.builder().modules("init").expected("metrics").start();

        assertTrue(jvmMetrics());
        assertEquals(0, scanners());
        assertFalse(exports());
    }

    @Test
    public void writtenMetricsChangeNothingForAnApplicationThatExpectsThem() {
        f = InstrumentFixture.builder().modules("init").expected("metrics").prop("metrics", "yes").start();

        assertTrue(jvmMetrics());
        assertEquals(0, scanners());
        assertFalse(exports());
    }

    @Test
    public void aNativeOutputBesideExpectedMetricsExportsAndScans() {
        f = InstrumentFixture.builder().modules("init").expected("metrics").prop("prometheus", "yes").start();

        assertTrue(jvmMetrics());
        assertEquals(1, scanners());
        assertTrue(exports());
    }

    @Test
    public void metricsOffWinsWhileOtherModulesCount() {
        f = InstrumentFixture.builder().catalog(BuiltinModules.catalog(), TestModules.metrics())
                .modules("init", "test/metrics").expected("metrics")
                .prop("prometheus", "yes").prop("metrics", "no").start();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("ROUTE", "/a");
        f.run("FX_COUNT", rec, Spy.ON_SUBMIT);

        assertFalse(jvmMetrics());
        assertEquals(0, scanners());
        assertFalse(exports());
        StoredCounter counter = (StoredCounter) f.agent().getMetricStore().find("fixture.request.count");
        assertEquals(1, counter.series().get(0).cell().value());
    }

    @Test
    public void otherExpectedOutputsDoNotStartTheMetrics() {
        f = InstrumentFixture.builder().modules("init").expected("spans", "traces").start();

        assertFalse(f.createdModules().contains("metrics"));
        assertFalse(jvmMetrics());
    }
}
