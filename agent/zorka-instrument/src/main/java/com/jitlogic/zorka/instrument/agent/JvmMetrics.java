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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.Metrics;

import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * JVM metrics under OpenTelemetry names ({@code jvm.*}, {@code process.uptime}), declared on the Module's
 * {@link Metrics} and refreshed by one {@code onCollect} observer, which reads every source once per collector
 * cycle (on the collector thread, so the state here needs no locking). Memory, threads, classes, GC and runtime
 * come from {@code java.lang.management} MXBeans; the Operating System attributes (file descriptors, process CPU)
 * from the {@code java.lang:type=OperatingSystem} MBean of a given MBean server, so no JDK-specific management
 * class is linked and an attribute a JVM lacks just yields no series. There is no Zabbix family: the {@code jvm.*}
 * Zabbix keys of {@code JvmModule} are unchanged.
 */
final class JvmMetrics {

    /** What the observer reads; the platform's MXBeans in production. */
    interface Sources {
        List<MemoryPoolMXBean> memoryPools();

        List<GarbageCollectorMXBean> garbageCollectors();

        ThreadMXBean threads();

        ClassLoadingMXBean classLoading();

        RuntimeMXBean runtime();

        /** @return the MBean server that holds {@code java.lang:type=OperatingSystem}, or null when there is none */
        MBeanServerConnection java();
    }

    private static final String POOL_NAME = "jvm.memory.pool.name";
    private static final String POOL_TYPE = "jvm.memory.type";
    private static final String GC_NAME = "jvm.gc.name";
    private static final String DAEMON = "jvm.thread.daemon";
    private static final long NANOS_PER_MILLI = 1000000L;

    private static final ObjectName OS;

    static {
        try {
            OS = new ObjectName("java.lang:type=OperatingSystem");
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final Sources sources;

    private final GaugeMetric memoryUsed;
    private final GaugeMetric memoryLimit;
    private final CallMetric gcDuration;
    private final GaugeMetric threadCount;
    private final CounterMetric threadStarted;
    private final GaugeMetric classCount;
    private final CounterMetric classLoaded;
    private final CounterMetric classUnloaded;
    private final GaugeMetric fdCount;
    private final GaugeMetric fdLimit;
    private final CounterMetric cpuTime;
    private final GaugeMetric cpuUtilization;
    private final GaugeMetric uptime;

    /** Pools that have a {@code jvm.memory.used} series, and those that have a limit series: [name, type]. */
    private final Set<List<String>> usedPools = new HashSet<List<String>>();
    private final Set<List<String>> limitedPools = new HashSet<List<String>>();

    JvmMetrics(Metrics metrics, Sources sources) {
        this.sources = sources;
        memoryUsed = metrics.gauge("jvm.memory.used", "By", null, POOL_NAME, POOL_TYPE);
        memoryLimit = metrics.gauge("jvm.memory.limit", "By", null, POOL_NAME, POOL_TYPE);
        gcDuration = metrics.call("jvm.gc.duration", "s", null, GC_NAME);
        threadCount = metrics.gauge("jvm.thread.count", "{thread}", null, DAEMON);
        threadStarted = metrics.counter("jvm.thread.started", "{thread}", null);
        classCount = metrics.gauge("jvm.class.count", "{class}", null);
        classLoaded = metrics.counter("jvm.class.loaded", "{class}", null);
        classUnloaded = metrics.counter("jvm.class.unloaded", "{class}", null);
        fdCount = metrics.gauge("jvm.file_descriptor.count", "{file_descriptor}", null);
        fdLimit = metrics.gauge("jvm.file_descriptor.limit", "{file_descriptor}", null);
        cpuTime = metrics.counter("jvm.cpu.time", "s", null);
        cpuUtilization = metrics.gauge("jvm.cpu.recent_utilization", "1", null);
        uptime = metrics.gauge("process.uptime", "s", null);
        metrics.onCollect(new Runnable() {
            @Override
            public void run() {
                collect();
            }
        });
    }

    /** @param java supplies the MBean server of the Operating System MBean at each cycle (may return null) */
    static JvmMetrics onPlatform(Metrics metrics, final Supplier<MBeanServerConnection> java) {
        return new JvmMetrics(metrics, new Sources() {
            @Override
            public List<MemoryPoolMXBean> memoryPools() {
                return ManagementFactory.getMemoryPoolMXBeans();
            }

            @Override
            public List<GarbageCollectorMXBean> garbageCollectors() {
                return ManagementFactory.getGarbageCollectorMXBeans();
            }

            @Override
            public ThreadMXBean threads() {
                return ManagementFactory.getThreadMXBean();
            }

            @Override
            public ClassLoadingMXBean classLoading() {
                return ManagementFactory.getClassLoadingMXBean();
            }

            @Override
            public RuntimeMXBean runtime() {
                return ManagementFactory.getRuntimeMXBean();
            }

            @Override
            public MBeanServerConnection java() {
                return java.get();
            }
        });
    }

    private void collect() {
        memory();
        gc();
        threads();
        classes();
        uptime.set(sources.runtime().getUptime() / 1000.0);
        operatingSystem();
    }

    private void memory() {
        Set<List<String>> used = new HashSet<List<String>>();
        Set<List<String>> limited = new HashSet<List<String>>();
        for (MemoryPoolMXBean pool : sources.memoryPools()) {
            MemoryUsage usage = pool.getUsage();
            if (usage == null) {
                continue;   // the pool is gone
            }
            String name = pool.getName();
            String type = pool.getType() == MemoryType.HEAP ? "heap" : "non_heap";
            List<String> key = java.util.Arrays.asList(name, type);
            memoryUsed.set(usage.getUsed(), name, type);
            used.add(key);
            if (usage.getMax() >= 0) {
                memoryLimit.set(usage.getMax(), name, type);
                limited.add(key);
            }
        }
        drop(memoryUsed, usedPools, used);
        drop(memoryLimit, limitedPools, limited);
    }

    /** Removes the series of pools that had one and have none now; {@code before} becomes {@code now}. */
    private static void drop(GaugeMetric metric, Set<List<String>> before, Set<List<String>> now) {
        for (List<String> key : before) {
            if (!now.contains(key)) {
                metric.remove(key.get(0), key.get(1));
            }
        }
        before.clear();
        before.addAll(now);
    }

    private void gc() {
        for (GarbageCollectorMXBean gc : sources.garbageCollectors()) {
            long count = gc.getCollectionCount();
            long millis = gc.getCollectionTime();
            if (count >= 0 && millis >= 0) {   // -1: undefined for this collector
                gcDuration.setTotals(count, millis * NANOS_PER_MILLI, gc.getName());
            }
        }
    }

    private void threads() {
        ThreadMXBean threads = sources.threads();
        int all = threads.getThreadCount();
        int daemon = threads.getDaemonThreadCount();
        threadCount.set(daemon, "true");
        threadCount.set(Math.max(0, all - daemon), "false");
        threadStarted.setTotal(threads.getTotalStartedThreadCount());
    }

    private void classes() {
        ClassLoadingMXBean classes = sources.classLoading();
        classCount.set(classes.getLoadedClassCount());
        classLoaded.setTotal(classes.getTotalLoadedClassCount());
        classUnloaded.setTotal(classes.getUnloadedClassCount());
    }

    private void operatingSystem() {
        MBeanServerConnection mbs = sources.java();
        if (mbs == null) {
            return;
        }
        Number open = number(mbs, "OpenFileDescriptorCount");
        if (open != null) {
            fdCount.set(open.doubleValue());
        }
        Number max = number(mbs, "MaxFileDescriptorCount");
        if (max != null) {
            fdLimit.set(max.doubleValue());
        }
        Number cpu = number(mbs, "ProcessCpuTime");
        if (cpu != null && cpu.longValue() >= 0) {
            cpuTime.setTotal(cpu.longValue() / 1000000000L);
        }
        Number load = number(mbs, "ProcessCpuLoad");
        if (load != null && load.doubleValue() >= 0) {
            cpuUtilization.set(load.doubleValue());
        }
    }

    /** @return the attribute of the Operating System MBean, or null when it is absent or not a number */
    private static Number number(MBeanServerConnection mbs, String attr) {
        try {
            Object v = mbs.getAttribute(OS, attr);
            return v instanceof Number ? (Number) v : null;
        } catch (Exception e) {
            return null;
        }
    }
}
