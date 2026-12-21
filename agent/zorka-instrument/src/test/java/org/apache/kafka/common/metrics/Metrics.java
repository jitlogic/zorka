package org.apache.kafka.common.metrics;

import org.apache.kafka.common.MetricName;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The client metric registry: {@code metrics} by name and {@code sensors} by sensor name, as kafka-clients keeps
 * them. The test helpers add a partition's {@code records-lag} sensor, remove a sensor and set a total.
 */
public class Metrics {

    @SuppressWarnings("rawtypes")
    private Map metrics = new ConcurrentHashMap<MetricName, KafkaMetric>();
    @SuppressWarnings("rawtypes")
    private Map sensors = new ConcurrentHashMap<String, Sensor>();

    /** A sensor {@code name} (e.g. {@code orders-0.records-lag}) whose {@code records-lag} metric is {@code v}. */
    @SuppressWarnings("unchecked")
    public void lag(String name, double v) {
        Sensor s = (Sensor) sensors.get(name);
        if (s == null) {
            s = new Sensor(name);
            sensors.put(name, s);
        }
        for (KafkaMetric m : s.metrics()) {
            if ("records-lag".equals(m.metricName().name())) {
                m.set(v);
                return;
            }
        }
        KafkaMetric m = new KafkaMetric(new MetricName("records-lag", "consumer-fetch-manager-metrics",
            Collections.<String, String>emptyMap()), v);
        s.add(m);
        s.add(new KafkaMetric(new MetricName("records-lag-max", "consumer-fetch-manager-metrics",
            Collections.<String, String>emptyMap()), v));
        metrics.put(m.metricName(), m);
    }

    /** A sensor with no {@code records-lag} metric. */
    @SuppressWarnings("unchecked")
    public void emptySensor(String name) {
        sensors.put(name, new Sensor(name));
    }

    public void removeSensor(String name) {
        sensors.remove(name);
    }

    /** Sets the cumulative metric {@code name} (e.g. {@code rebalance-total}) to {@code v}. */
    @SuppressWarnings("unchecked")
    public void total(String name, double v) {
        for (Object o : metrics.values()) {
            KafkaMetric m = (KafkaMetric) o;
            if (name.equals(m.metricName().name())) {
                m.set(v);
                return;
            }
        }
        KafkaMetric m = new KafkaMetric(new MetricName(name, "consumer-coordinator-metrics",
            Collections.<String, String>emptyMap()), v);
        metrics.put(m.metricName(), m);
    }

    /** Makes {@code metrics()} of sensor {@code name} throw. */
    public void failSensor(String name) {
        ((Sensor) sensors.get(name)).fail();
    }

    /** Makes {@code metricValue()} of the {@code records-lag} metric of sensor {@code name} throw. */
    public void failValue(String name) {
        for (KafkaMetric m : ((Sensor) sensors.get(name)).metrics()) {
            m.fail();
        }
    }

    /** Replaces the sensor map (e.g. by one whose every method throws). */
    @SuppressWarnings("rawtypes")
    public void sensors(Map sensors) {
        this.sensors = sensors;
    }
}
