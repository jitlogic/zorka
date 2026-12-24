package com.jitlogic.zorka.instrument.annotations;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One {@code @Timed}, {@code @Counter} or {@code @Gauge} of a method. Immutable. */
final class MetricOutput {

    /** Where the value of a label comes from. */
    static final class LabelSource {

        private final Value value;
        private final Set<String> allowed;

        /**
         * @param value   null for a label that never has a value
         * @param allowed allowed values, empty for the limit on distinct ones
         */
        LabelSource(Value value, List<String> allowed) {
            this.value = value;
            this.allowed = new HashSet<String>(allowed);
        }

        /** @return null when the label is to be left out */
        private String get(Call call, Map<String, Object> record, BoundedValues limit) {
            Object v = value != null ? value.get(call, record) : null;
            if (v == null) {
                return null;
            }
            String text = v.toString(); // a text, a number or a boolean
            return allowed.isEmpty() ? limit.limit(text) : allowed.contains(text) ? text : FailureRules.OTHER;
        }
    }

    private final SharedMetrics.Metric metric;

    /** Name of the {@code Outcome}. */
    private final String on;
    private final Value when;
    private final Value number;
    private final LabelSource[] labels;

    /** The values of the labels when they are the same for every call, else null. */
    private final String[] constantLabels;

    /**
     * @param when   condition, null for always
     * @param number what to add or the sample, null for {@code @Timed}
     * @param labels in the order of the metric's labels
     */
    MetricOutput(SharedMetrics.Metric metric, String on, Value when, Value number, LabelSource[] labels) {
        this.metric = metric;
        this.on = on;
        this.when = when;
        this.number = number;
        this.labels = labels;
        boolean constant = true;
        for (LabelSource l : labels) {
            constant &= l.value == null || l.value.constant();
        }
        this.constantLabels = constant ? labels(null, null) : null;
    }

    boolean isTimed() {
        return metric.kind == SharedMetrics.Kind.TIMED;
    }

    /** True when the update depends on whether the call failed. */
    boolean needsOutcome() {
        return isTimed() || !on.equals("ANY");
    }

    void addValuesTo(List<Value> values) {
        if (when != null) {
            values.add(when);
        }
        if (number != null) {
            values.add(number);
        }
        for (LabelSource l : labels) {
            if (l.value != null) {
                values.add(l.value);
            }
        }
    }

    /**
     * Records a call that has ended.
     *
     * @param nanos     duration
     * @param errorType null when the call did not fail
     */
    void update(Call call, Map<String, Object> record, long nanos, String errorType) {
        if (on.equals(errorType == null ? "ERROR" : "SUCCESS")
            || when != null && !Boolean.TRUE.equals(when.get(call, record))) {
            return;
        }
        if (isTimed()) {
            metric.call.record(nanos, errorType != null ? metric.errorTypes.limit(errorType) : null,
                labels(call, record));
            return;
        }
        Object n = number.get(call, record);
        if (n == null) {
            return;
        }
        double d = ((Number) n).doubleValue();
        if (metric.gauge != null) {
            metric.gauge.set(d, labels(call, record));
        } else if (d >= 0) { // before rounding: -0.4 is not counted
            metric.counter.add(n instanceof Long ? (Long) n : Math.round(d), labels(call, record));
        }
    }

    private String[] labels(Call call, Map<String, Object> record) {
        if (constantLabels != null) {
            return constantLabels;
        }
        String[] ret = new String[labels.length];
        for (int i = 0; i < ret.length; i++) {
            ret[i] = labels[i].get(call, record, metric.limits[i]);
        }
        return ret;
    }
}
