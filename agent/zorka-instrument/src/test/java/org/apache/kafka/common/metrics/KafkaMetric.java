package org.apache.kafka.common.metrics;

import org.apache.kafka.common.MetricName;

/** One client metric: its value is set by the test; {@code metricValue()} throws when told to. */
public final class KafkaMetric {

    private final MetricName metricName;
    private volatile double value;
    private volatile boolean failing;

    KafkaMetric(MetricName metricName, double value) {
        this.metricName = metricName;
        this.value = value;
    }

    public MetricName metricName() {
        return metricName;
    }

    void set(double value) {
        this.value = value;
    }

    void fail() {
        this.failing = true;
    }

    public Object metricValue() {
        if (failing) {
            throw new IllegalStateException("metricValue failed");
        }
        return value;
    }
}
