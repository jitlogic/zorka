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

import com.jitlogic.zorka.common.tracedata.Metric;
import com.jitlogic.zorka.common.tracedata.PerfSample;

import java.util.LinkedHashMap;

/**
 * A sample of a declared metric, as the collector puts it into its {@code OTEL_METRICS} record. Its {@link Metric}
 * has domain {@link #DOMAIN}, the OTel name as name and the OTel attributes of the series as attributes (in label
 * order), so {@code metrics.filter.*} and {@code metrics.attr.*} apply as to scanner samples. Outputs name it with
 * {@link MetricNames}.
 */
public final class OtelSample extends PerfSample {

    /** Metric domain of every OTel sample (for {@code metrics.filter.*}). */
    public static final String DOMAIN = "otel";

    private final MetricKind kind;
    private final String unit;
    private final String suffix;
    private final Double le;

    /**
     * @param attrs  OTel attributes of the series in label order (absent values left out)
     * @param suffix {@link MetricNames#BUCKET}, {@link MetricNames#COUNT}, {@link MetricNames#SUM} or null
     * @param le     upper bound of a bucket sample, null for the others
     */
    public OtelSample(MetricDefinition def, LinkedHashMap<String, Object> attrs, String suffix, Double le,
                      Number value) {
        super(0, value);
        this.kind = def.kind();
        this.unit = def.unit();
        this.suffix = suffix;
        this.le = le;
        setMetric(new Metric(0, def.otelName(), def.otelName(), DOMAIN, attrs));
    }

    public MetricKind kind() {
        return kind;
    }

    public String otelName() {
        return getMetric().getName();
    }

    public String unit() {
        return unit;
    }

    /** @return the sample suffix, or null for a counter's or gauge's only sample */
    public String suffix() {
        return suffix;
    }

    /** @return the bucket's upper bound, or null when not a bucket sample */
    public Double le() {
        return le;
    }

    @Override
    public String toString() {
        return "OtelSample(" + otelName() + (suffix != null ? ":" + suffix : "") + getMetric().getAttrs()
                + (le != null ? " le=" + le : "") + ", " + getValue() + ")";
    }
}
