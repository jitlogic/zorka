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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.CounterCell;
import com.jitlogic.zorka.core.metrics.GaugeCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredCall;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.metrics.StoredGauge;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.MBeanServer;
import javax.management.MBeanServerBuilder;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;
import static org.junit.Assert.*;

/**
 * {@link JvmMetrics} over proxy MXBeans and a test {@code java.lang:type=OperatingSystem} MBean: what one collector
 * cycle puts in the store (mapping, units, labels, removal of vanished pools, absent attributes).
 */
public class MetricsJvmSourcesUnitTest {

    private static final long MB = 1024 * 1024;

    /** The sources the test Module builds {@link JvmMetrics} over. */
    private static JvmMetrics.Sources sources;

    /** Module that declares the JVM metrics over {@link #sources}. */
    public static class JvmHolder extends AgentModule {
        public JvmHolder(ModuleContext ctx) {
            super(ctx);
            new JvmMetrics(ctx.metrics(), sources);
        }
    }

    /** Standard MBean with the Operating System attributes that exist on every JDK 8+ Unix. */
    public interface FullOsMBean {
        long getOpenFileDescriptorCount();
        long getMaxFileDescriptorCount();
        long getProcessCpuTime();
        double getProcessCpuLoad();
    }

    public static class FullOs implements FullOsMBean {
        public long getOpenFileDescriptorCount() { return 42; }
        public long getMaxFileDescriptorCount() { return 1024; }
        public long getProcessCpuTime() { return 3500000000L; }
        public double getProcessCpuLoad() { return 0.25; }
    }

    /** Operating System MBean without file descriptors (a Windows JDK, say). */
    public interface CpuOnlyOsMBean {
        long getProcessCpuTime();
        double getProcessCpuLoad();
    }

    public static class CpuOnlyOs implements CpuOnlyOsMBean {
        public long getProcessCpuTime() { return 2000000000L; }
        public double getProcessCpuLoad() { return -1.0; }
    }

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;

    private final List<MemoryPoolMXBean> pools = new ArrayList<MemoryPoolMXBean>();
    private final List<GarbageCollectorMXBean> gcs = new ArrayList<GarbageCollectorMXBean>();
    private final Map<String, Object> threads = new HashMap<String, Object>();
    private final Map<String, Object> classes = new HashMap<String, Object>();
    private final Map<String, Object> runtime = new HashMap<String, Object>();
    private MBeanServerConnection osServer;

    @Before
    public void setUp() throws Exception {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
        threads.put("getThreadCount", 12);
        threads.put("getDaemonThreadCount", 5);
        threads.put("getTotalStartedThreadCount", 30L);
        classes.put("getLoadedClassCount", 800);
        classes.put("getTotalLoadedClassCount", 900L);
        classes.put("getUnloadedClassCount", 100L);
        runtime.put("getUptime", 90500L);
        pools.add(pool("Eden", MemoryType.HEAP, 10 * MB, 100 * MB));
        pools.add(pool("Metaspace", MemoryType.NON_HEAP, 20 * MB, -1));
        gcs.add(gc("Young", 4, 120));
        osServer = os(new FullOs(), FullOsMBean.class);
        sources = new JvmMetrics.Sources() {
            public List<MemoryPoolMXBean> memoryPools() { return new ArrayList<MemoryPoolMXBean>(pools); }
            public List<GarbageCollectorMXBean> garbageCollectors() { return new ArrayList<GarbageCollectorMXBean>(gcs); }
            public ThreadMXBean threads() { return fake(ThreadMXBean.class, threads); }
            public ClassLoadingMXBean classLoading() { return fake(ClassLoadingMXBean.class, classes); }
            public RuntimeMXBean runtime() { return fake(RuntimeMXBean.class, runtime); }
            public MBeanServerConnection java() { return osServer; }
        };
    }

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        sources = null;
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    private void start() {
        f = InstrumentFixture.builder()
            .catalog(ModuleCatalog.of(entry("test/jvm", JvmHolder.class.getName(), ctx -> new JvmHolder(ctx))))
            .modules("test/jvm").start();
        assertEquals(0, f.configErrors());
    }

    private void cycle() {
        taskScheduler.runCycle("*");
    }

    // ------------------------------------------------------------------------------------------------ fakes

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, final Map<String, Object> values) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, m, args) -> {
            if (!values.containsKey(m.getName())) {
                throw new UnsupportedOperationException(m.getName());
            }
            return values.get(m.getName());
        });
    }

    private static MemoryPoolMXBean pool(String name, MemoryType type, long used, long max) {
        Map<String, Object> v = new HashMap<String, Object>();
        v.put("getName", name);
        v.put("getType", type);
        v.put("getUsage", new MemoryUsage(0, used, used, max));
        return fake(MemoryPoolMXBean.class, v);
    }

    private static GarbageCollectorMXBean gc(String name, long count, long millis) {
        Map<String, Object> v = new HashMap<String, Object>();
        v.put("getName", name);
        v.put("getCollectionCount", count);
        v.put("getCollectionTime", millis);
        return fake(GarbageCollectorMXBean.class, v);
    }

    private static <T> MBeanServerConnection os(T bean, Class<T> iface) throws Exception {
        MBeanServer mbs = new MBeanServerBuilder().newMBeanServer("test", null, null);
        mbs.registerMBean(new javax.management.StandardMBean(bean, iface),
            new ObjectName("java.lang:type=OperatingSystem"));
        return mbs;
    }

    // ----------------------------------------------------------------------------------------------- reading

    private StoredMetric<?> metric(String name) {
        return f.agent().getMetricStore().find(name);
    }

    /** Gauge series by comma-joined label values. */
    private Map<String, Double> gauge(String name) {
        Map<String, Double> res = new LinkedHashMap<String, Double>();
        StoredMetric<?> m = metric(name);
        assertTrue(name + " declared", m instanceof StoredGauge);
        for (Series<GaugeCell> s : ((StoredGauge) m).series()) {
            res.put(String.join(",", s.labelValues()), s.cell().value());
        }
        return res;
    }

    private Map<String, Long> counter(String name) {
        Map<String, Long> res = new LinkedHashMap<String, Long>();
        StoredMetric<?> m = metric(name);
        assertTrue(name + " declared", m instanceof StoredCounter);
        for (Series<CounterCell> s : ((StoredCounter) m).series()) {
            res.put(String.join(",", s.labelValues()), s.cell().value());
        }
        return res;
    }

    // -------------------------------------------------------------------------------------------------- tests

    @Test
    public void testDeclaresTheMetricsWithOtelNamesUnitsAndNoZabbixFamily() {
        start();
        Map<String, String> units = new LinkedHashMap<String, String>();
        units.put("jvm.memory.used", "By");
        units.put("jvm.memory.limit", "By");
        units.put("jvm.gc.duration", "s");
        units.put("jvm.thread.count", "{thread}");
        units.put("jvm.thread.started", "{thread}");
        units.put("jvm.class.count", "{class}");
        units.put("jvm.class.loaded", "{class}");
        units.put("jvm.class.unloaded", "{class}");
        units.put("jvm.file_descriptor.count", "{file_descriptor}");
        units.put("jvm.file_descriptor.limit", "{file_descriptor}");
        units.put("jvm.cpu.time", "s");
        units.put("jvm.cpu.recent_utilization", "1");
        units.put("process.uptime", "s");
        for (Map.Entry<String, String> e : units.entrySet()) {
            StoredMetric<?> m = metric(e.getKey());
            assertNotNull(e.getKey(), m);
            assertEquals(e.getKey(), e.getValue(), m.definition().unit());
            assertNull(e.getKey(), m.definition().zabbixFamily());
        }
    }

    @Test
    public void testOneCycleFillsEveryMetric() {
        start();
        cycle();

        Map<String, Double> used = gauge("jvm.memory.used");
        assertEquals(2, used.size());
        assertEquals(10.0 * MB, used.get("Eden,heap"), 0);
        assertEquals(20.0 * MB, used.get("Metaspace,non_heap"), 0);
        Map<String, Double> limit = gauge("jvm.memory.limit");
        assertEquals("pool without a maximum has no limit series: " + limit, 1, limit.size());
        assertEquals(100.0 * MB, limit.get("Eden,heap"), 0);

        assertEquals(12 - 5.0, gauge("jvm.thread.count").get("false"), 0);
        assertEquals(5.0, gauge("jvm.thread.count").get("true"), 0);
        assertEquals(30L, (long) counter("jvm.thread.started").get(""));
        assertEquals(800.0, gauge("jvm.class.count").get(""), 0);
        assertEquals(900L, (long) counter("jvm.class.loaded").get(""));
        assertEquals(100L, (long) counter("jvm.class.unloaded").get(""));
        assertEquals(90.5, gauge("process.uptime").get(""), 1e-9);

        assertEquals(42.0, gauge("jvm.file_descriptor.count").get(""), 0);
        assertEquals(1024.0, gauge("jvm.file_descriptor.limit").get(""), 0);
        assertEquals(3L, (long) counter("jvm.cpu.time").get(""));
        assertEquals(0.25, gauge("jvm.cpu.recent_utilization").get(""), 0);

        StoredCall gc = (StoredCall) metric("jvm.gc.duration");
        assertEquals(1, gc.series().size());
        Series<CallCell> s = gc.series().get(0);
        assertEquals("Young", s.labelValues()[0]);
        assertEquals(4, s.cell().count());
        assertEquals(0.120 * 1e9, s.cell().sumNanos(), 0);
    }

    @Test
    public void testCountersFollowTheSourcesFromCycleToCycle() {
        start();
        cycle();
        threads.put("getTotalStartedThreadCount", 35L);
        classes.put("getTotalLoadedClassCount", 950L);
        gcs.clear();
        gcs.add(gc("Young", 6, 200));
        cycle();

        assertEquals(35L, (long) counter("jvm.thread.started").get(""));
        assertEquals(950L, (long) counter("jvm.class.loaded").get(""));
        Series<CallCell> s = ((StoredCall) metric("jvm.gc.duration")).series().get(0);
        assertEquals(6, s.cell().count());
        assertEquals(0.200 * 1e9, s.cell().sumNanos(), 0);
    }

    @Test
    public void testPoolThatDisappearsLosesItsSeries() {
        start();
        cycle();
        assertEquals(2, gauge("jvm.memory.used").size());
        assertEquals(1, gauge("jvm.memory.limit").size());

        pools.remove(0); // Eden
        cycle();

        assertEquals(gauge("jvm.memory.used").toString(), 1, gauge("jvm.memory.used").size());
        assertNotNull(gauge("jvm.memory.used").get("Metaspace,non_heap"));
        assertTrue(gauge("jvm.memory.limit").toString(), gauge("jvm.memory.limit").isEmpty());
    }

    @Test
    public void testPoolWhoseMaximumBecomesUndefinedLosesItsLimitSeries() {
        start();
        cycle();
        assertEquals(1, gauge("jvm.memory.limit").size());

        pools.set(0, pool("Eden", MemoryType.HEAP, 11 * MB, -1));
        cycle();

        assertTrue(gauge("jvm.memory.limit").isEmpty());
        assertEquals(11.0 * MB, gauge("jvm.memory.used").get("Eden,heap"), 0);
    }

    @Test
    public void testMissingOsAttributesGiveNoSeriesForThoseMetrics() throws Exception {
        osServer = os(new CpuOnlyOs(), CpuOnlyOsMBean.class);
        start();
        cycle();

        assertTrue(gauge("jvm.file_descriptor.count").isEmpty());
        assertTrue(gauge("jvm.file_descriptor.limit").isEmpty());
        assertEquals(2L, (long) counter("jvm.cpu.time").get(""));
        assertTrue("negative load is not available", gauge("jvm.cpu.recent_utilization").isEmpty());
        assertFalse(gauge("jvm.thread.count").isEmpty());
    }

    @Test
    public void testNoJavaMBeanServerOrOneWithoutTheOsBeanGivesNoOsMetrics() throws Exception {
        osServer = null;
        start();
        cycle();
        assertTrue(gauge("jvm.file_descriptor.count").isEmpty());
        assertTrue(counter("jvm.cpu.time").isEmpty());
        assertFalse(gauge("process.uptime").isEmpty());

        osServer = new MBeanServerBuilder().newMBeanServer("empty", null, null);
        cycle();
        assertTrue(gauge("jvm.file_descriptor.limit").isEmpty());
        assertEquals(0, f.configErrors());
    }
}
