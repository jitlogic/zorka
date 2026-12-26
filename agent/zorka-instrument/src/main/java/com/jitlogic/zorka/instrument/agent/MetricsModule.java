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
import com.jitlogic.zorka.common.http.HttpService;
import com.jitlogic.zorka.common.http.HttpTextOutput;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.integ.TcpTextOutput;
import com.jitlogic.zorka.core.mbeans.MBeanServerRegistry;
import com.jitlogic.zorka.core.metrics.MetricCollector;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricNames;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.perfmon.PerfAttrFilter;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.perfmon.PerfSampleFilter;
import com.jitlogic.zorka.core.perfmon.TraceOutputJmxScanner;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Metrics (Module {@code metrics}): declared metrics (the JVM's among them, see {@link JvmMetrics}) and the Zorka
 * statistics scanned from JMX, pushed to InfluxDB, OpenTSDB, Graphite or a Prometheus push gateway, or published for
 * Prometheus at {@code /metrics} of the agent's HTTP service. Runs when {@code metrics} is on (default: when any of
 * those outputs is on, or when the application of an Embedded Agent expects metrics); then the agent's collector of
 * declared metrics exports them (as OTel-named samples) to the same outputs. For an application that expects metrics,
 * without such an output, it only declares the JVM metrics.
 */
public class MetricsModule extends AgentModule {

    private final List<TaskHandle> tasks = new ArrayList<TaskHandle>();

    private final List<String> outputNames = new ArrayList<String>();

    public MetricsModule(ModuleContext ctx) {
        super(ctx);
        ctx.require(TracerModule.class);
        ctx.require(JvmModule.class);

        ModuleConfig cfg = ctx.config();
        if (cfg.bool("metrics", wanted(ctx))) {
            ctx.log().info("Enabling metrics collection.");
            AgentInstance agent = AgentModules.agent(ctx);
            jvmMetrics(agent);
            // The second half: "metrics = yes" exports in the Standalone Agent, also without a native output.
            if (nativeOutput(cfg) || !agent.getConfig().expects(AgentConfig.EXPECTED_METRICS)) {
                export(cfg, agent);
            }
        }
    }

    /** @return whether somebody takes the metrics: a native output or the application of an Embedded Agent */
    static boolean wanted(ModuleContext ctx) {
        return nativeOutput(ctx.config())
            || AgentModules.agent(ctx).getConfig().expects(AgentConfig.EXPECTED_METRICS);
    }

    /** @return whether an output of this Module is on */
    private static boolean nativeOutput(ModuleConfig cfg) {
        return cfg.bool("influxdb", false) || cfg.bool("opentsdb", false) || cfg.bool("graphite", false)
            || cfg.bool("prometheus", false) || cfg.bool("prometheus.push", false);
    }

    /** The JVM metrics: declared on the metrics API, refreshed once per collector cycle. */
    private void jvmMetrics(AgentInstance agent) {
        final MBeanServerRegistry mbsRegistry = agent.getMBeanServerRegistry();
        JvmMetrics.onPlatform(ctx.metrics(), () -> mbsRegistry.lookup("java"));
    }

    /** What only the native outputs need: the collector's export, the filters, the scanner and the outputs. */
    private void export(ModuleConfig cfg, AgentInstance agent) {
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
            String name = "InfluxDB " + AgentModules.shown(c.get("url"));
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
            outputNames.add(name);
        }

        if (cfg.bool("opentsdb", false)) {
            Map<String, String> c = withDefaults(cfg, "opentsdb", "url", "http://localhost:4242", "report", "none");
            ctx.log().info("Enabling OpenTSDB: sending data to " + c.get("url"));
            String name = "OpenTSDB " + AgentModules.shown(c.get("url"));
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
            outputNames.add(name);
        }

        if (cfg.bool("graphite", false)) {
            Map<String, String> c = withDefaults(cfg, "graphite", "addr", "127.0.0.1:2003", "prefix", "zorka");
            ctx.log().info("Enabling Graphite (TCP): sending data to:" + c.get("addr"));
            TcpTextOutput tcp = perfmon.tcpTextOutput("GRAPHITE-PUSH-TCP", c);
            AgentModules.output(ctx, perfmon.graphitePushOutput(c, attrs, attrFilter, sampleFilter, tcp), tcp);
            outputNames.add("Graphite " + AgentModules.shown(c.get("addr")));
        }

        if (cfg.bool("prometheus.push", false)) {
            Map<String, String> c = withDefaults(cfg, "prometheus.push", "url", "http://localhost:9191");
            ctx.log().info("Enabling Prometheus Push Gateway: sending data to:" + c.get("url"));
            HttpTextOutput http = perfmon.httpTextOutput("PROMETHEUS-PUSH-HTTP", c, null, null);
            AgentModules.output(ctx, perfmon.prometheusPushOutput(c, attrs, attrFilter, sampleFilter, http), http);
            outputNames.add("Prometheus push gateway " + AgentModules.shown(c.get("url")));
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
                outputNames.add("Prometheus");
            }
        }
    }

    /**
     * @return {@code metrics.series.max} of the agent's metric store: the bound of the objects a Module tracks for its
     *         gauges, for instrumentation packages that may not reach the store themselves
     */
    public static int seriesMax(ModuleContext ctx) {
        return AgentModules.agent(ctx).getMetricStore().seriesMax();
    }

    /** @return the name of a label in Prometheus */
    public static String prometheusLabel(String name) {
        return MetricNames.label(name, '_');
    }

    /**
     * Looks among the declared metrics, those of the agent included, for one that Prometheus would mix up with a new
     * one: the metric or one of its samples has the same name there.
     *
     * @param kind {@code CALL}, {@code COUNTER} or {@code GAUGE}
     * @return the name of the first such metric, null when there is none; a metric of the same name is not one
     */
    public static String sameInPrometheus(ModuleContext ctx, String kind, String name, String unit) {
        Set<String> names = prometheusNames(MetricKind.valueOf(kind), name, unit);
        for (StoredMetric<?> m : AgentModules.agent(ctx).getMetricStore().metrics()) {
            MetricDefinition def = m.definition();
            if (!def.otelName().equals(name)
                && !Collections.disjoint(names, prometheusNames(def.kind(), def.otelName(), def.unit()))) {
                return def.otelName();
            }
        }
        return null;
    }

    private static Set<String> prometheusNames(MetricKind kind, String name, String unit) {
        String base = MetricNames.base(name, unit, kind, '_');
        Set<String> ret = new HashSet<String>();
        ret.add(base);
        if (kind == MetricKind.CALL) {
            for (String suffix : new String[] {MetricNames.BUCKET, MetricNames.COUNT, MetricNames.SUM}) {
                ret.add(MetricNames.sample(base, suffix, '_'));
            }
        }
        return ret;
    }

    /** Counts one tracked object dropped over its bound in {@code StateDropped} (any thread: one atomic add). */
    public static void countStateDropped() {
        AgentDiagnostics.inc(AgentDiagnostics.STATE_DROPPED);
    }

    /**
     * Counts one object that did not fit in a full {@code tracer.async.max}-bounded table in {@code AsyncOverflow}
     * (any thread: one atomic add).
     */
    public static void countAsyncOverflow() {
        AgentDiagnostics.inc(AgentDiagnostics.ASYNC_OVERFLOW);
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

    /** @return short names of the native outputs that this Module has created, in their order, without credentials */
    public List<String> outputNames() {
        return Collections.unmodifiableList(outputNames);
    }

    List<TaskHandle> tasks() {
        return tasks;
    }
}
