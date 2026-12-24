package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.agent.MetricsModule;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The metrics of all annotated methods by name. The first declaration of a name makes the metric, equal ones share it,
 * with the limits of its label values, and others are refused, as are names that Prometheus can't tell apart. A metric is kept until the Module stops. Thread-safe.
 */
final class SharedMetrics {

    enum Kind {
        TIMED("@Timed", "CALL"), COUNTER("@Counter", "COUNTER"), GAUGE("@Gauge", "GAUGE");

        final String annotation;

        /** Kind of the metric in core. */
        private final String metricKind;

        Kind(String annotation, String metricKind) {
            this.annotation = annotation;
            this.metricKind = metricKind;
        }

        /** Simple name of the annotation. */
        String type() {
            return annotation.substring(1);
        }
    }

    /** A declared metric; the handle of its kind is set, unless the agent refused it. */
    static final class Metric {
        final Kind kind;
        final CallMetric call;
        final CounterMetric counter;
        final GaugeMetric gauge;
        final List<String> labels;

        /** Per label. */
        final BoundedValues[] limits;
        final BoundedValues errorTypes;

        private final String unit;
        private final String family;
        private final boolean refused;

        private Metric(Metrics metrics, int maxValues, Kind kind, String name, String unit, String family,
                       List<String> labels) {
            this.kind = kind;
            this.unit = unit;
            this.family = family;
            this.labels = labels;
            String[] names = labels.toArray(new String[0]);
            call = kind == Kind.TIMED ? metrics.call(name, unit, family, names) : null;
            counter = kind == Kind.COUNTER ? metrics.counter(name, unit, family, names) : null;
            gauge = kind == Kind.GAUGE ? metrics.gauge(name, unit, family, names) : null;
            // The store answers a clash with an inert handle. The API can't ask for that, but only the inert handle is
            // a metric of several kinds.
            Object handle = call != null ? call : counter != null ? counter : gauge;
            refused = handle instanceof CallMetric && handle instanceof CounterMetric;
            limits = new BoundedValues[names.length];
            for (int i = 0; i < limits.length; i++) {
                limits[i] = new BoundedValues(maxValues);
            }
            errorTypes = new BoundedValues(maxValues);
        }

        /** What another declaration has different, empty when nothing. */
        private String difference(Kind kind, String unit, String family, List<String> labels) {
            List<String> ret = new ArrayList<String>();
            if (kind != this.kind) {
                return "as " + this.kind.annotation + ", not " + kind.annotation;
            }
            if (!unit.equals(this.unit)) {
                ret.add("with unit '" + this.unit + "', not '" + unit + "'");
            }
            if (!family.equals(this.family)) {
                ret.add("with family '" + this.family + "', not '" + family + "'");
            }
            if (!labels.equals(this.labels)) {
                ret.add("with labels " + this.labels + ", not " + labels);
            }
            return String.join(", ", ret);
        }
    }

    private final ModuleContext ctx;
    private final Metrics metrics;
    private final int maxValues;

    /** Guarded by this. */
    private final Map<String, Metric> byName = new HashMap<String, Metric>();

    /**
     * @param metrics   where the metrics are declared
     * @param maxValues most distinct values of a label
     */
    SharedMetrics(ModuleContext ctx, Metrics metrics, int maxValues) {
        this.ctx = ctx;
        this.metrics = metrics;
        this.maxValues = maxValues;
    }

    /**
     * @param labels names of the labels, sorted
     * @throws IllegalArgumentException with a message for the warning, when the name, or what Prometheus makes of it,
     *                                  is taken by a different metric
     */
    synchronized Metric declare(Kind kind, String name, String unit, String family, List<String> labels) {
        Metric metric = byName.get(name);
        if (metric == null) {
            String same = MetricsModule.sameInPrometheus(ctx, kind.metricKind, name, unit);
            if (same != null) {
                throw new IllegalArgumentException("the metric '" + same + "' already has this name in Prometheus");
            }
            metric = new Metric(metrics, maxValues, kind, name, unit, family, labels);
            byName.put(name, metric);
        }
        if (metric.refused) {
            throw new IllegalArgumentException("the agent has another metric of the name '" + name + "'");
        }
        String difference = metric.difference(kind, unit, family, labels);
        if (!difference.isEmpty()) {
            throw new IllegalArgumentException("metric '" + name + "' is already declared elsewhere " + difference);
        }
        return metric;
    }
}
