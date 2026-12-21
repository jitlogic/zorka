package org.apache.kafka.clients.consumer;

import org.apache.kafka.common.metrics.Metrics;
import org.apache.kafka.common.serialization.Deserializer;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The consumer of kafka-clients. It declares none of the version-dependent fields itself; its two subclasses carry
 * them as the real classes do: {@link LegacyKafkaConsumer} (3.3–3.6: {@code groupId}, {@code metrics},
 * {@code closed}, no {@code delegate}) and {@link DelegatingKafkaConsumer} (3.7+: only {@code delegate}, a
 * {@code ClassicKafkaConsumer} or an {@code AsyncKafkaConsumer}). A reader that looks fields up the class chain sees
 * exactly the real layouts. {@code poll} returns the records set with {@link #willReturn}; {@code commitSync} throws
 * the error set with {@link #willFail}.
 *
 * <p>A consumer built through {@link #build} ends, as in kafka-clients, in the package-private
 * {@code (ConsumerConfig, Deserializer, Deserializer)} constructor; its shape ({@link #SHAPE}) and registry
 * ({@link #REGISTRY}) come from the configuration. Such a consumer and its delegate are hostile: every method
 * (also {@code hashCode}, {@code equals}, {@code toString}) counts one call in {@link #HOSTILE_CALLS} and throws, so
 * a test shows that the agent never calls them.</p>
 */
public abstract class KafkaConsumer<K, V> {

    /** Configuration key of the shape: {@code legacy} (default), {@code classic} or {@code async}. */
    public static final String SHAPE = "zorka.test.shape";
    /** Configuration key of the {@link Metrics} registry of the consumer. */
    public static final String REGISTRY = "zorka.test.registry";
    /** Calls of a hostile consumer's or delegate's methods. */
    public static final AtomicInteger HOSTILE_CALLS = new AtomicInteger();

    private final boolean hostile;
    private ConsumerRecords<K, V> next;
    private RuntimeException failure;

    KafkaConsumer() {
        this.hostile = false;
    }

    KafkaConsumer(ConsumerConfig config, Deserializer<K> keyDeserializer, Deserializer<V> valueDeserializer) {
        this.hostile = true;
    }

    /** As an application builds a consumer from its configuration map. */
    public static <K, V> KafkaConsumer<K, V> build(Map<String, Object> configs) {
        Object shape = null;
        try {
            shape = configs.get(SHAPE);
        } catch (RuntimeException e) {
            // a hostile configuration: the legacy shape without a registry
        }
        if ("classic".equals(shape) || "async".equals(shape)) {
            return new DelegatingKafkaConsumer<K, V>(new ConsumerConfig(configs), (String) shape);
        }
        return new LegacyKafkaConsumer<K, V>(new ConsumerConfig(configs));
    }

    /** @return the registry of the configuration, or null */
    static Metrics registryOf(ConsumerConfig config) {
        try {
            Object r = config.get(REGISTRY);
            return r instanceof Metrics ? (Metrics) r : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    void called() {
        if (hostile) {
            HOSTILE_CALLS.incrementAndGet();
            throw new IllegalStateException("the agent called a consumer method");
        }
    }

    @Override
    public int hashCode() {
        called();
        return super.hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        called();
        return super.equals(obj);
    }

    @Override
    public String toString() {
        called();
        return super.toString();
    }

    public abstract void close();

    /** @param shape {@code legacy} (3.3–3.6), {@code classic} or {@code async} (3.7+ delegates) */
    public static <K, V> KafkaConsumer<K, V> create(String shape, String group) {
        if ("classic".equals(shape) || "async".equals(shape)) {
            return new DelegatingKafkaConsumer<K, V>(shape, group);
        }
        return new LegacyKafkaConsumer<K, V>(group);
    }

    public void willReturn(ConsumerRecords<K, V> records) {
        called();
        this.next = records;
    }

    public void willFail(RuntimeException failure) {
        called();
        this.failure = failure;
    }

    public ConsumerRecords<K, V> poll(Duration timeout) {
        return poll(timeout.toMillis(), true);
    }

    @Deprecated
    public ConsumerRecords<K, V> poll(long timeoutMs) {
        return poll(timeoutMs, false);
    }

    private ConsumerRecords<K, V> poll(long timeoutMs, boolean includeMetadataInTimeout) {
        called();
        if (failure != null) {
            throw failure;
        }
        return next;
    }

    public void commitSync() {
        commitSync(Duration.ofMillis(60000));
    }

    public void commitSync(Duration timeout) {
        called();
        if (failure != null) {
            throw failure;
        }
    }

    public void commitSync(Map<?, ?> offsets) {
        commitSync(offsets, Duration.ofMillis(60000));
    }

    public void commitSync(Map<?, ?> offsets, Duration timeout) {
        commitSync(timeout);
    }
}
