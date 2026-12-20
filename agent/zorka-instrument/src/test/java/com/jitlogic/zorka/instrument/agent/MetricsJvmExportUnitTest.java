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

import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * The JVM metrics of Module {@code metrics} over the platform's real MXBeans: the Prometheus text of {@code /metrics}
 * (an {@link HttpTextEndpoint} fed by a Prometheus output the test adds, as the Module does with {@code zorka.http}
 * on) after collector cycles, and the {@code jvm.*} Zabbix keys that stay.
 */
public class MetricsJvmExportUnitTest {

    private static final Pattern TYPE_OR_NAME_LABEL = Pattern.compile("[{,](type|name)=\"");

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;
    private HttpTextEndpoint endpoint;

    @Before
    public void startAgent() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();

        f = InstrumentFixture.builder().tracer(true).modules("jvm", "metrics")
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("metrics.attr.exclude", "host")
            .start();
        assertEquals(0, f.configErrors());

        ZorkaLib zorka = f.agent().getZorkaLib();
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        f.agent().getTracerLib().output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr,
            perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"), zorka.listCfg("metrics.attr.exclude")),
            perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"), zorka.mapCfg("metrics.filter.exclude")),
            endpoint));
    }

    @After
    public void tearDown() throws Exception {
        f.close();
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    private List<String> scrape() {
        List<String> lines = new ArrayList<String>();
        for (String l : endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString().split("\n")) {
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

    private static boolean unix() {
        return !System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    @Test
    public void testPrometheusHasTheJvmSeriesUnderOtelNames() throws Exception {
        taskScheduler.runCycle("*");
        taskScheduler.runCycle("*");   // the second cycle sees CPU load and uptime of a running process
        List<String> l = scrape();

        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            String type = pool.getType().name().equals("HEAP") ? "heap" : "non_heap";
            assertEquals(pool.getName() + ": " + l, 1, starting(l,
                "jvm_memory_used_bytes{jvm_memory_pool_name=\"" + pool.getName() + "\",jvm_memory_type=\"" + type
                    + "\"}").size());
            if (pool.getUsage().getMax() >= 0) {
                assertEquals(pool.getName(), 1, starting(l, "jvm_memory_limit_bytes{jvm_memory_pool_name=\""
                    + pool.getName() + "\",jvm_memory_type=\"" + type + "\"}").size());
            }
        }
        for (String name : new String[]{"jvm_memory_limit_bytes", "jvm_gc_duration_seconds_count",
            "jvm_gc_duration_seconds_sum", "jvm_thread_count", "jvm_thread_started_total", "jvm_class_count",
            "jvm_class_loaded_total", "jvm_class_unloaded_total", "jvm_cpu_time_seconds_total",
            "process_uptime_seconds"}) {
            assertFalse(name + ": " + l, starting(l, name).isEmpty());
        }
        assertEquals(l.toString(), 2, starting(l, "jvm_thread_count{jvm_thread_daemon=").size());
        assertTrue(l.toString(), l.contains("# TYPE jvm_gc_duration_seconds histogram"));
        assertTrue(l.toString(), l.contains("# TYPE jvm_thread_started_total counter"));
        assertTrue(l.toString(), l.contains("# TYPE jvm_memory_used_bytes gauge"));

        Object load = ManagementFactory.getPlatformMBeanServer().getAttribute(
            new ObjectName("java.lang:type=OperatingSystem"), "ProcessCpuLoad");
        if (load instanceof Double && (Double) load >= 0) {
            assertFalse(l.toString(), starting(l, "jvm_cpu_recent_utilization_ratio").isEmpty());
        }
        if (unix()) {
            assertFalse(l.toString(), starting(l, "jvm_file_descriptor_count").isEmpty());
            assertFalse(l.toString(), starting(l, "jvm_file_descriptor_limit").isEmpty());
        }
    }

    @Test
    public void testNoJvmSeriesHasATypeOrNameLabelOrComesFromTheLegacyScanner() {
        taskScheduler.runCycle("*");
        List<String> jvm = new ArrayList<String>();
        for (String l : scrape()) {
            if (l.startsWith("jvm_") || l.startsWith("process_") || l.startsWith("system_")) {
                jvm.add(l);
            }
        }
        assertFalse(jvm.isEmpty());
        for (String l : jvm) {
            assertFalse(l, TYPE_OR_NAME_LABEL.matcher(l).find());
            for (String legacy : new String[]{"jvm_threads_", "jvm_classes_", "jvm_memory_max", "jvm_gc_count",
                "jvm_gc_sum", "process_files_", "process_cpu_time", "system_load_average"}) {
                assertFalse(l, l.startsWith(legacy));
            }
        }
        assertEquals("only the ZORKA_STATS scanner remains", 1, f.module(MetricsModule.class).tasks().size());
    }

    @Test
    public void testJvmZabbixKeysStillAnswer() {
        String pool = ManagementFactory.getMemoryPoolMXBeans().get(0).getName();
        assertTrue(f.zabbix("jvm.memutil[\"" + pool + "\"]") instanceof Double);
        Object heap = f.zabbix("jvm.heaputil[\"HeapMemoryUsage\"]");
        assertTrue(String.valueOf(heap), heap instanceof Double && (Double) heap > 0.0);
        Object fd = f.zabbix("jvm.fdutil[]");
        assertTrue(String.valueOf(fd), fd == null || fd instanceof Double);
    }
}
