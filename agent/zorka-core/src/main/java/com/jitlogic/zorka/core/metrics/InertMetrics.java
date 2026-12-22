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
package com.jitlogic.zorka.core.metrics;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.Metrics;

/**
 * What a declaration returns when nothing is declared (a disabled Probe Group, a configuration error): every
 * method does nothing, and Spy processors given it pass records through.
 */
public final class InertMetrics implements Metrics, CallMetric, CounterMetric, GaugeMetric {

    public static final InertMetrics INSTANCE = new InertMetrics();

    /** The inert gauge set: declares and tracks nothing. */
    public static final GaugeSet GAUGE_SET = new GaugeSet() {
        @Override
        public GaugeSet gauge(String otelName, String unit, String constLabels, String... getterPath) {
            return this;
        }

        @Override
        public GaugeSet optionalGauge(String otelName, String unit, String constLabels, String... getterPath) {
            return this;
        }

        @Override
        public void track(Object obj, String instance) {
        }
    };

    private InertMetrics() {
    }

    @Override
    public CallMetric call(String otelName, String unit, String zabbixFamily, String... labelAttrs) {
        return this;
    }

    @Override
    public CounterMetric counter(String otelName, String unit, String zabbixFamily, String... labelAttrs) {
        return this;
    }

    @Override
    public GaugeMetric gauge(String otelName, String unit, String zabbixFamily, String... labelAttrs) {
        return this;
    }

    @Override
    public void onCollect(Runnable observer) {
    }

    @Override
    public GaugeSet gaugeSet(String zabbixFamily, String instanceLabel) {
        return GAUGE_SET;
    }

    @Override
    public void record(long durationNanos, String errorType, String... labelValues) {
    }

    @Override
    public void setTotals(long count, long sumNanos, String... labelValues) {
    }

    @Override
    public void add(long delta, String... labelValues) {
    }

    @Override
    public void setTotal(long total, String... labelValues) {
    }

    @Override
    public void set(double value, String... labelValues) {
    }

    @Override
    public void remove(String... labelValues) {
    }
}
