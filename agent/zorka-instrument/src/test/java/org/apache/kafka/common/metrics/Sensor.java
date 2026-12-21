package org.apache.kafka.common.metrics;

import org.apache.kafka.common.MetricName;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A sensor: its metrics, copied out under the sensor's lock by the package-private {@code metrics()}. */
public final class Sensor {

    private final String name;
    private final Map<MetricName, KafkaMetric> metrics = new LinkedHashMap<MetricName, KafkaMetric>();
    private volatile boolean failing;

    Sensor(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    synchronized void add(KafkaMetric m) {
        metrics.put(m.metricName(), m);
    }

    void fail() {
        this.failing = true;
    }

    synchronized List<KafkaMetric> metrics() {
        if (failing) {
            throw new IllegalStateException("metrics failed");
        }
        return new ArrayList<KafkaMetric>(metrics.values());
    }
}
