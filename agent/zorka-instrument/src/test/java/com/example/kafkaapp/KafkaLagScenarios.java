package com.example.kafkaapp;

import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.metrics.Metrics;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * Consumers built as an application builds them (from a configuration map) over a test registry; the tests
 * reach them through {@code TransformingLoader.call} and keep consumers and registries as plain objects.
 */
public final class KafkaLagScenarios {

    private KafkaLagScenarios() {
    }

    public static Object registry() {
        return new Metrics();
    }

    /** @param shape {@code legacy} (3.3–3.6), {@code classic} or {@code async} (3.7+ delegates) */
    public static Object consumer(String shape, String group, Object registry) {
        Map<String, Object> configs = new HashMap<String, Object>();
        if (group != null) {
            configs.put("group.id", group);
        }
        configs.put(KafkaConsumer.SHAPE, shape);
        configs.put(KafkaConsumer.REGISTRY, registry);
        return KafkaConsumer.<String, String>build(configs);
    }

    /** A consumer whose configuration values are the map given (e.g. one whose every method throws). */
    @SuppressWarnings("unchecked")
    public static Object consumerWithValues(Map<?, ?> values) {
        return KafkaConsumer.<String, String>build((Map<String, Object>) values);
    }

    /** A consumer whose configuration throws when asked for {@code group.id}. */
    public static Object consumerWithFailingGroup(String shape, Object registry) {
        Map<String, Object> configs = new HashMap<String, Object>() {
            @Override
            public Object get(Object key) {
                if ("group.id".equals(key)) {
                    throw new IllegalStateException("group.id");
                }
                return super.get(key);
            }
        };
        configs.put(KafkaConsumer.SHAPE, shape);
        configs.put(KafkaConsumer.REGISTRY, registry);
        return KafkaConsumer.<String, String>build(configs);
    }

    public static void lag(Object registry, String sensor, double v) {
        ((Metrics) registry).lag(sensor, v);
    }

    public static void emptySensor(Object registry, String sensor) {
        ((Metrics) registry).emptySensor(sensor);
    }

    public static void removeSensor(Object registry, String sensor) {
        ((Metrics) registry).removeSensor(sensor);
    }

    public static void total(Object registry, String name, double v) {
        ((Metrics) registry).total(name, v);
    }

    public static void failSensor(Object registry, String sensor) {
        ((Metrics) registry).failSensor(sensor);
    }

    public static void failValue(Object registry, String sensor) {
        ((Metrics) registry).failValue(sensor);
    }

    public static void sensors(Object registry, Map<?, ?> sensors) {
        ((Metrics) registry).sensors(sensors);
    }

    /** Marks the consumer closed as {@code close()} does, by reflection (its methods throw). */
    public static void close(Object consumer) throws Exception {
        Object target = hasField(consumer, "delegate") ? field(consumer, "delegate") : consumer;
        set(target, "closed", Boolean.TRUE);
    }

    public static int hostileCalls() {
        return KafkaConsumer.HOSTILE_CALLS.get();
    }

    public static void resetHostileCalls() {
        KafkaConsumer.HOSTILE_CALLS.set(0);
    }

    private static boolean hasField(Object obj, String name) {
        try {
            obj.getClass().getDeclaredField(name);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }

    private static Object field(Object obj, String name) throws Exception {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(obj);
    }

    private static void set(Object obj, String name, Object value) throws Exception {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(obj, value);
    }
}
