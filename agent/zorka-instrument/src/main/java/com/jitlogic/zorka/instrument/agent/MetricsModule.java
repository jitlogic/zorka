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
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.http.HttpService;
import com.jitlogic.zorka.common.http.HttpTextOutput;
import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.integ.TcpTextOutput;
import com.jitlogic.zorka.core.metrics.MetricCollector;
import com.jitlogic.zorka.core.perfmon.PerfAttrFilter;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.perfmon.PerfSampleFilter;
import com.jitlogic.zorka.core.perfmon.TraceOutputJmxScanner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Metrics (Module {@code metrics}): JVM and agent statistics scanned from JMX and pushed to InfluxDB, OpenTSDB,
 * Graphite or a Prometheus push gateway, or published for Prometheus at {@code /metrics} of the agent's HTTP
 * service. Runs when {@code metrics} is on (default: when any of those outputs is on); then the agent's collector of
 * declared metrics exports them (as OTel-named samples) to the same outputs.
 */
public class MetricsModule extends AgentModule {

    private final List<TaskHandle> tasks = new ArrayList<TaskHandle>();

    public MetricsModule(ModuleContext ctx) {
        super(ctx);
        ctx.require(TracerModule.class);
        ctx.require(JvmModule.class);

        ModuleConfig cfg = ctx.config();
        boolean anyOutput = cfg.bool("influxdb", false) || cfg.bool("opentsdb", false) || cfg.bool("graphite", false)
            || cfg.bool("prometheus", false) || cfg.bool("prometheus.push", false);
        if (cfg.bool("metrics", anyOutput)) {
            metrics(cfg, AgentModules.agent(ctx));
        }
    }

    private void metrics(ModuleConfig cfg, AgentInstance agent) {
        ctx.log().info("Enabling metrics collection.");
        ZorkaLib zorka = agent.getZorkaLib();
        PerfMonLib perfmon = agent.getPerfMonLib();
        Map<String, String> attrs = ctx.agentAttrs();

        int interval = cfg.intValue("metrics.interval", 10000);
        int delay = cfg.intValue("metrics.delay", 10000);

        PerfAttrFilter attrFilter = perfmon.attrFilter(attrs,
            cfg.list("metrics.attr.include"), cfg.list("metrics.attr.exclude"));
        PerfSampleFilter sampleFilter = perfmon.sampleFilter(
            cfg.map("metrics.filter.include"), cfg.map("metrics.filter.exclude"));

        // Declared metrics: the agent's collector submits its OTEL_METRICS records to the tracer outputs
        final MetricCollector collector = agent.getMetricCollector();
        collector.exportTo(agent.getTracer());
        ctx.onStop(() -> collector.exportTo(null));

        TraceOutputJmxScanner jvmStats = perfmon.scanner("JVM_STATS",

            // Memory Pools
            zorka.query("java", "java.lang:type=MemoryPool,*", "type", "name").get("Usage").get("used")
                .metric(perfmon.metric("java.lang", "jvm.memory.used", "Memory pool ${ATTR.name} usage", "bytes", "gauge")),
            zorka.query("java", "java.lang:type=MemoryPool,*", "type", "name").get("Usage").get("max")
                .metric(perfmon.metric("java.lang", "jvm.memory.max", "Memory pool ${ATTR.name} limit", "bytes", "gauge")),

            // Garbage Collectors
            zorka.query("java", "java.lang:type=GarbageCollector,*", "type", "name").get("CollectionCount")
                .metric(perfmon.metric("java.lang", "jvm.gc", "GC cycle frequency", "seconds", "summary/count")),
            zorka.query("java", "java.lang:type=GarbageCollector,*", "type", "name").get("CollectionTime")
                .metric(perfmon.metric("java.lang", "jvm.gc", "GC CPU time", "s", "summary/sum").divide(1000)),

            // Threading
            zorka.query("java", "java.lang:type=Threading", "type").get("ThreadCount")
                .metric(perfmon.metric("java.lang", "jvm.threads.all", "JVM threads total", "threads", "gauge")),
            zorka.query("java", "java.lang:type=Threading", "type").get("DaemonThreadCount")
                .metric(perfmon.metric("java.lang", "jvm.threads.deamon", "JVM daemon threads", "threads", "gauge")),
            zorka.query("java", "java.lang:type=Threading", "type").get("TotalStartedThreadCount")
                .metric(perfmon.metric("java.lang", "jvm.threads.created", "JVM threads creation", "threads", "counter")),

            // Class Loaders
            zorka.query("java", "java.lang:type=ClassLoading", "type").get("LoadedClassCount")
                .metric(perfmon.metric("java.lang", "jvm.classes.loaded", "Loaded Class Count", "classes", "gauge")),
            zorka.query("java", "java.lang:type=ClassLoading", "type").get("UnloadedClassCount")
                .metric(perfmon.metric("java.lang", "jvm.classes.unloads", "Unloaded Classes", "classes", "counter")),
            zorka.query("java", "java.lang:type=ClassLoading", "type").get("TotalLoadedClassCount")
                .metric(perfmon.metric("java.lang", "jvm.classes.loads", "Loaded Classes", "classes", "counter")),

            // Operating System, Runtime
            zorka.query("java", "java.lang:type=OperatingSystem", "type").get("OpenFileDescriptorCount")
                .metric(perfmon.metric("java.lang", "process.files.open", "File Descriptors Open", "files", "gauge")),
            zorka.query("java", "java.lang:type=OperatingSystem", "type").get("MaxFileDescriptorCount")
                .metric(perfmon.metric("java.lang", "process.files.max", "Maximum File Descriptors", "files", "gauge")),
            zorka.query("java", "java.lang:type=OperatingSystem", "type").get("ProcessCpuTime")
                .metric(perfmon.metric("java.lang", "process.cpu.time", "JVM process CPU time", "seconds", "counter").divide(1000000000)),
            zorka.query("java", "java.lang:type=OperatingSystem", "type").get("ProcessCpuLoad")
                .metric(perfmon.metric("java.lang", "system.load.average", "JVM Process CPU Load", "1m", "gauge")),
            zorka.query("java", "java.lang:type=Runtime", "type").get("Uptime")
                .metric(perfmon.metric("java.lang", "process.uptime", "Process Uptime", "seconds", "gauge").divide(1000))
        );
        jvmStats.setAttachResults(true);
        tasks.add(ctx.schedule(jvmStats, interval, delay));

        // Basic metrics collection for all ZorkaStats
        TraceOutputJmxScanner zorkaStats = perfmon.scanner("ZORKA_STATS",
            zorka.query("java", "zorka:type=ZorkaStats,*", "type", "name")
                .listAs("**", "section").listAs("**", "tag").get("calls")
                .metric(perfmon.metric("zorka", "zorka.stats", "${ATTR.name}.${ATTR.section}.${ATTR.tag}: calls", "calls", "summary/count")),
            zorka.query("java", "zorka:type=ZorkaStats,*", "type", "name")
                .listAs("**", "section").listAs("**", "tag").get("time")
                .metric(perfmon.metric("zorka", "zorka.stats", "${ATTR.name}.${ATTR.section}.${ATTR.tag}: calls", "calls", "summary/sum").divide(1000)),
            zorka.query("java", "zorka:type=ZorkaStats,*", "type", "name")
                .listAs("**", "section").listAs("**", "tag").get("errors")
                .metric(perfmon.metric("zorka", "zorka.stats", "${ATTR.name}.${ATTR.section}.${ATTR.tag}: errors", "errors", "counter")));
        zorkaStats.setAttachResults(true);
        tasks.add(ctx.schedule(zorkaStats, interval, delay));

        if (cfg.bool("influxdb", false)) {
            Map<String, String> c = withDefaults(cfg, "influxdb", "url", "http://localhost:8086", "db", "zorka");
            ctx.log().info("Enabling InfluxDB: sending data to " + c.get("url"));
            Map<String, String> params = new HashMap<String, String>();
            params.put("db", c.get("db"));
            params.put("precision", "ms");
            c.put("url", endpoint(c.get("url"), "write"));
            if (c.get("user") != null) {
                params.put("u", c.get("user"));
            }
            if (c.get("pass") != null) {
                params.put("p", agent.getUtilLib().pwddec(c.get("pass")));
            }
            HttpTextOutput http = perfmon.httpTextOutput("INFLUXDB-PUSH-HTTP", c, params, null);
            AgentModules.output(ctx, perfmon.influxPushOutput(c, attrs, attrFilter, sampleFilter, http), http);
        }

        if (cfg.bool("opentsdb", false)) {
            Map<String, String> c = withDefaults(cfg, "opentsdb", "url", "http://localhost:4242", "report", "none");
            ctx.log().info("Enabling OpenTSDB: sending data to " + c.get("url"));
            c.put("url", endpoint(c.get("url"), "api/put"));
            Map<String, String> params = new HashMap<String, String>();
            String report = c.get("report");
            if ("summary".equals(report)) {
                params.put("summary", "true");
            }
            if ("detail".equals(report)) {
                params.put("detail", "true");
            }
            HttpTextOutput http = perfmon.httpTextOutput("OPENTSDB-PUSH-HTTP", c, params, null);
            AgentModules.output(ctx, perfmon.tsdbPushOutput(c, attrs, attrFilter, sampleFilter, http), http);
        }

        if (cfg.bool("graphite", false)) {
            Map<String, String> c = withDefaults(cfg, "graphite", "addr", "127.0.0.1:2003", "prefix", "zorka");
            ctx.log().info("Enabling Graphite (TCP): sending data to:" + c.get("addr"));
            TcpTextOutput tcp = perfmon.tcpTextOutput("GRAPHITE-PUSH-TCP", c);
            AgentModules.output(ctx, perfmon.graphitePushOutput(c, attrs, attrFilter, sampleFilter, chunks(tcp)), tcp);
        }

        if (cfg.bool("prometheus.push", false)) {
            Map<String, String> c = withDefaults(cfg, "prometheus.push", "url", "http://localhost:9191");
            ctx.log().info("Enabling Prometheus Push Gateway: sending data to:" + c.get("url"));
            HttpTextOutput http = perfmon.httpTextOutput("PROMETHEUS-PUSH-HTTP", c, null, null);
            AgentModules.output(ctx, perfmon.prometheusPushOutput(c, attrs, attrFilter, sampleFilter, http), http);
        }

        if (cfg.bool("prometheus", false)) {
            ctx.log().info("Enabling Prometheus metrics");
            final HttpService httpService = agent.getHttpService();
            if (httpService != null) {
                ctx.log().info("Publishing Prometheus URI via HTTP: /metrics");
                HttpTextEndpoint endpoint = perfmon.httpTextEndpoint("/metrics", interval * 2L, "\n");
                httpService.addEndpoint("/metrics", endpoint);
                ctx.onStop(() -> httpService.removeEndpoint("/metrics"));
                AgentModules.output(ctx, perfmon.prometheusPushOutput(cfg.map("prometheus"), attrs, attrFilter,
                    sampleFilter, endpoint));
            }
        }
    }

    /** @return the defaults (key, value pairs) overlaid by the configuration entries under {@code prefix} */
    private static Map<String, String> withDefaults(ModuleConfig cfg, String prefix, String... defaults) {
        Map<String, String> ret = new HashMap<String, String>();
        for (int i = 0; i < defaults.length; i += 2) {
            ret.put(defaults[i], defaults[i + 1]);
        }
        ret.putAll(cfg.map(prefix));
        return ret;
    }

    private static String endpoint(String url, String path) {
        return url + (url.endsWith("/") ? "" : "/") + path;
    }

    /** The TCP output takes what the push output gives it, as the metrics script passed it (generics aside). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ZorkaSubmitter<PerfTextChunk> chunks(TcpTextOutput tcp) {
        return (ZorkaSubmitter) tcp;
    }

    List<TaskHandle> tasks() {
        return tasks;
    }
}
