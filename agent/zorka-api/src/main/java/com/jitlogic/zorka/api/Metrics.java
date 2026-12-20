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
package com.jitlogic.zorka.api;

/**
 * Declares metrics, the way a Module exports numbers under OpenTelemetry names: {@link ModuleContext#metrics()}
 * for the Module as a whole, {@link ProbeGroup#metrics()} for the metrics fed by a Probe Group's Probes. The agent
 * keeps them in one store, exports them (Prometheus, push outputs) and answers Zabbix family keys for them.
 *
 * <p>Declaring the same metric again (same kind, name, unit, family and labels, from any Module) returns the shared
 * metric; it is removed when the last Module that declared it stops. A declaration that clashes with a metric of
 * the same name, or a metric of a disabled Probe Group, returns an inert handle: its methods do nothing.</p>
 *
 * <p>Label values must come from a bounded set: route templates, method names, status classes, never raw URLs,
 * SQL text or ids. A metric keeps at most {@code metrics.series.max} (default 1000) label combinations, the rest
 * is counted in one series labelled {@code otel.metric.overflow=true}.</p>
 *
 * @since 1.1
 */
public interface Metrics {

    /**
     * Declares a call metric (an OpenTelemetry histogram of durations plus an error count).
     *
     * @param otelName     OpenTelemetry metric name, e.g. {@code http.server.request.duration}
     * @param unit         {@code s} or {@code ms}
     * @param zabbixFamily prefix of the Zabbix family keys of this metric, or null for no Zabbix keys
     * @param labelAttrs   names of the label attributes, in the order the label values are given
     */
    CallMetric call(String otelName, String unit, String zabbixFamily, String... labelAttrs);

    /** Declares a monotonic counter; the arguments are those of {@link #call}, the unit is UCUM. */
    CounterMetric counter(String otelName, String unit, String zabbixFamily, String... labelAttrs);

    /** Declares a gauge; the arguments are those of {@link #call}, the unit is UCUM. */
    GaugeMetric gauge(String otelName, String unit, String zabbixFamily, String... labelAttrs);

    /**
     * Registers an observer that runs on the agent's collector thread before each collection, to refresh gauges
     * and cumulative metrics from other sources. It is removed when the Module stops. An observer that throws is
     * logged once, and the other observers still run.
     */
    void onCollect(Runnable observer);

    /**
     * Declares a set of state gauges read from tracked objects (see {@link GaugeSet}). Its Zabbix keys are
     * {@code <zabbixFamily>.<stat>[<instance>,…]} and {@code <zabbixFamily>.discovery}, one row per live instance.
     *
     * @param zabbixFamily  prefix of the Zabbix keys of the set, or null for no Zabbix keys
     * @param instanceLabel OpenTelemetry attribute holding the instance name, e.g.
     *                      {@code db.client.connection.pool.name}
     */
    GaugeSet gaugeSet(String zabbixFamily, String instanceLabel);
}
