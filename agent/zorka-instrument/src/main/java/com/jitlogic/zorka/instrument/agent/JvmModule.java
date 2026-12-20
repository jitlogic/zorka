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
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TaskHandle;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.common.util.FileTrapper;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.perfmon.HiccupMeter;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.perfmon.ThreadMonitor;
import com.jitlogic.zorka.core.perfmon.ThreadMonitorDumper;

import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLConnection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * JVM monitoring (Module {@code jvm}): hiccup meter, thread monitor and dumper, HTTP client tracing of the JDK's
 * {@code HttpURLConnection}, and the {@code jvm.*} Zabbix keys of the JVM templates.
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

        boolean trace = false;
        boolean dtrace = false;
        if (cfg.bool("tracer", false)) {
            TracerModule tm = ctx.require(TracerModule.class);
            trace = tm.traceEnabled();
            dtrace = tm.dtraceEnabled();
        }

        if (cfg.bool("jvm.httpclient.trace", false)) {
            httpClientTrace(trace, dtrace);
        }

        if (cfg.bool("jvm.thread.monitor", false)) {
            threadMonitor(cfg, agent, perfmon);
        }

        if (cfg.bool("zorka.mbs.autoregister", false)) {
            autoregister();
        }

        ZabbixModule.tagMetadata(ctx, "JVM");
    }

    private void httpClientTrace(boolean trace, boolean dtrace) {
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();
        // Null slots are skipped by the agent.
        spy.add(spy.instrument("SUN_HTTP_CLIENT_CONNECT")
            .onEnter(spy.fetchArg("THIS", 0),
                trace ? spy.subchain(
                    tracer.begin(TraceTypes.HTTP),
                    tracer.formatAttr("span.kind", "CLIENT"),
                    tracer.formatAttrs(ctx.agentAttrs())
                ) : null,
                httpClientHeaders(),
                dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, "THIS", new HttpUrlConnectionCarrier(ctx.dyn())) : null,
                tracer.procAttr(Tracer.PA_MAP_OF_LISTS_1, "http.request.header.", "HDR_OUT"))
            .onReturn(spy.fetchRetVal("STATUS"))
            .onError(tracer.markError())
            .onSubmit(
                tracer.formatAttr("url.full", "${THIS.URL}"),
                httpClientServer(tracer),
                tracer.formatAttr("http.response.status_code", "${STATUS}"),
                tracer.formatAttr("http.request.method", "${THIS.requestMethod}"))
            .include(spy.byMethod(0, "sun.net.www.protocol.http.HttpURLConnection", "plainConnect0", null)));
    }

    /**
     * Puts the request headers of the connection in {@code THIS} into {@code HDR_OUT}, the names in lower case
     * (the first of names that differ only in case wins).
     */
    static SpyProcessor httpClientHeaders() {
        return rec -> {
            Object obj = rec.get("THIS");
            if (obj instanceof URLConnection) {
                Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
                for (Map.Entry<String, List<String>> e : ((URLConnection) obj).getRequestProperties().entrySet()) {
                    if (e.getKey() != null && !out.containsKey(e.getKey().toLowerCase(Locale.ROOT))) {
                        out.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
                    }
                }
                rec.put("HDR_OUT", out);
            }
            return rec;
        };
    }

    /** Sets {@code server.address} and {@code server.port} (the default port of the scheme when the URL has none). */
    private static SpyProcessor httpClientServer(final Tracer tracer) {
        return rec -> {
            Object obj = rec.get("THIS");
            URL url = obj instanceof URLConnection ? ((URLConnection) obj).getURL() : null;
            if (url != null && url.getHost() != null && !url.getHost().isEmpty()) {
                tracer.newAttr("server.address", url.getHost());
                int port = url.getPort() >= 0 ? url.getPort() : url.getDefaultPort();
                if (port >= 0) {
                    tracer.newAttr("server.port", port);
                }
            }
            return rec;
        };
    }

    /**
     * Request headers of a {@code HttpURLConnection} before it connects: read with {@code getRequestProperty}, written
     * to the JDK-internal header fields ({@code requests}, {@code userHeaders}). Best effort: a missing or
     * inaccessible field is skipped; a connection that is already connected throws and is skipped by the agent.
     */
    static final class HttpUrlConnectionCarrier implements CarrierAccess {
        private final Dyn dyn;

        HttpUrlConnectionCarrier(Dyn dyn) {
            this.dyn = dyn;
        }

        @Override
        public String get(Object carrier, String name) {
            return carrier instanceof URLConnection ? ((URLConnection) carrier).getRequestProperty(name) : null;
        }

        @Override
        public void set(Object carrier, String name, String value) {
            Object requests = dyn.field(carrier, "requests");
            Object userHeaders = dyn.field(carrier, "userHeaders");
            if (requests != null) {
                dyn.callOrThrow(requests, "add", name, value);
            }
            if (userHeaders != null) {
                dyn.callOrThrow(userHeaders, "add", name, value);
            }
        }
    }

    private void threadMonitor(ModuleConfig cfg, AgentInstance agent, PerfMonLib perfmon) {
        ctx.log().info("Enabling thread monitoring.");

        if (cfg.bool("jvm.thread.dumper", false)) {
            ctx.log().info("Enabling thread contention dumper.");
            FileTrapper trapper = zorkaLib.rollingFileTrapper("threads", "INFO",
                cfg.string("jvm.thread.dumper.log.path", ZorkaUtil.path("${zorka.log.dir}", "thread-dumps.log")),
                cfg.intValue("jvm.thread.dumper.log.num", 4),
                cfg.kilo("jvm.thread.dumper.log.size", 4 * 1024 * 1024),
                false);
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
