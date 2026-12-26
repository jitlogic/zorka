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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.TaskHandle;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.common.util.FileTrapper;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.perfmon.HiccupMeter;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.perfmon.ThreadMonitor;
import com.jitlogic.zorka.core.perfmon.ThreadMonitorDumper;

import java.io.File;
import java.lang.management.ManagementFactory;

/**
 * JVM monitoring (Module {@code jvm}): hiccup meter, thread monitor and dumper, and the {@code jvm.*} Zabbix keys of
 * the JVM templates. The JDK's HTTP clients are Module {@code http/jdk-client}.
 */
public class JvmModule extends AgentModule {

    private static final String MBS = "java";

    private final ZorkaLib zorkaLib;
    private ThreadMonitor monitor;
    private TaskHandle monitorTask;
    private TaskHandle dumperTask;

    public JvmModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        AgentInstance agent = AgentModules.agent(ctx);
        zorkaLib = agent.getZorkaLib();
        PerfMonLib perfmon = agent.getPerfMonLib();

        if (cfg.bool("jvm.hiccup", true)) {
            final HiccupMeter meter = perfmon.cpuHiccup(MBS,
                cfg.string("jvm.hiccup.mbean", "zorka:type=ZorkaStats,name=Hiccup"), "CPU", 10, 30000);
            meter.start();
            ctx.onStop(() -> meter.stop());
        }

        if (cfg.bool("jvm.thread.monitor", false)) {
            threadMonitor(cfg, agent, perfmon);
        }

        if (cfg.bool("zorka.mbs.autoregister", false)) {
            autoregister();
        }

        ZabbixModule.tagMetadata(ctx, "JVM");
    }

    private void threadMonitor(ModuleConfig cfg, AgentInstance agent, PerfMonLib perfmon) {
        ctx.log().info("Enabling thread monitoring.");

        FileTrapper trapper = cfg.bool("jvm.thread.dumper", false) ? dumperLog(cfg, agent.getConfig()) : null;
        if (trapper != null) {
            ThreadMonitorDumper dumper = perfmon.threadDumper(trapper,
                cfg.intValue("jvm.thread.dumper.thr.max", 4),
                cfg.intValue("jvm.thread.dumper.thread.cpu.min", 30),
                cfg.intValue("jvm.thread.dumper.total.cpu.min", 100),
                cfg.intValue("jvm.thread.dumper.stack.depth", 8));
            long interval = cfg.longValue("jvm.thread.dumper.interval", 60000);
            dumperTask = ctx.schedule(dumper, interval, interval);
        }

        monitor = perfmon.threadMonitor();
        long interval = cfg.longValue("jvm.thread.monitor.interval", 10000);
        monitorTask = ctx.schedule(monitor, interval, interval);
    }

    /** @return the trapper of the thread dumps; null when there is no directory to write them to */
    private FileTrapper dumperLog(ModuleConfig cfg, AgentConfig config) {
        String key = "jvm.thread.dumper.log.path";
        String path = cfg.string(key, ZorkaUtil.path("${zorka.log.dir}", "thread-dumps.log"));
        // A literal path is not formatted: it must arrive at the file trapper as written.
        boolean literal = config.isLiteral(key);
        if (!literal && config.needsMissingLogDir(config.formatCfg(path))) {
            config.missingDir("jvm.thread.dumper", key, "zorka.log.dir");
            return null;
        }
        ctx.log().info("Enabling thread contention dumper.");
        int num = cfg.intValue("jvm.thread.dumper.log.num", 4);
        long size = cfg.kilo("jvm.thread.dumper.log.size", 4 * 1024 * 1024);
        return literal
            ? zorkaLib.rollingFileTrapper("threads", "INFO", new File(path), num, size, false)
            : zorkaLib.rollingFileTrapper("threads", "INFO", path, num, size, false);
    }

    /** Registers the platform MBean server as {@code java}, unless an MBean server is registered under that name. */
    public void autoregister() {
        if (!zorkaLib.isMbsRegistered(MBS)) {
            zorkaLib.registerMbs(MBS, ManagementFactory.getPlatformMBeanServer());
            ctx.log().info("Registered platform mbean server as 'java'");
        } else {
            ctx.log().info("Platform mbean server already registered. Skipping.");
        }
    }

    /** @return used/peak max of a memory pool in percent; null when not available, 0.0 when either is 0 */
    @ZabbixKey("jvm.memutil")
    public Double memutil(String name) {
        String bean = "java.lang:name=" + name + ",type=MemoryPool";
        return util(zorkaLib.jmx(MBS, bean, "Usage", "used"), zorkaLib.jmx(MBS, bean, "PeakUsage", "max"));
    }

    /** @return used/max of a heap attribute ({@code HeapMemoryUsage}, {@code NonHeapMemoryUsage}) in percent */
    @ZabbixKey("jvm.heaputil")
    public Double heaputil(String attr) {
        String bean = "java.lang:type=Memory";
        return util(zorkaLib.jmx(MBS, bean, attr, "used"), zorkaLib.jmx(MBS, bean, attr, "max"));
    }

    /** @return open/max file descriptors in percent */
    @ZabbixKey("jvm.fdutil")
    public Double fdutil() {
        String bean = "java.lang:type=OperatingSystem";
        return util(zorkaLib.jmx(MBS, bean, "OpenFileDescriptorCount"), zorkaLib.jmx(MBS, bean, "MaxFileDescriptorCount"));
    }

    private static Double util(Object used, Object max) {
        if (!(used instanceof Number) || !(max instanceof Number)) {
            return null;
        }
        if (used.equals(0L) || max.equals(0L)) {
            return 0.0;
        }
        return 100.0 * ((Number) used).longValue() / ((Number) max).longValue();
    }

    /** @return 1-minute average of the thread monitor; null when it does not run ({@code jvm.thread.monitor}) */
    @ZabbixKey("jvm.thread.monitor.avg1")
    public Double threadMonitorAvg1() {
        return monitor != null ? monitor.getAvg1() : null;
    }

    /** @return 5-minute average of the thread monitor; null when it does not run */
    @ZabbixKey("jvm.thread.monitor.avg5")
    public Double threadMonitorAvg5() {
        return monitor != null ? monitor.getAvg5() : null;
    }

    /** @return 15-minute average of the thread monitor; null when it does not run */
    @ZabbixKey("jvm.thread.monitor.avg15")
    public Double threadMonitorAvg15() {
        return monitor != null ? monitor.getAvg15() : null;
    }

    TaskHandle monitorTask() {
        return monitorTask;
    }

    TaskHandle dumperTask() {
        return dumperTask;
    }
}
