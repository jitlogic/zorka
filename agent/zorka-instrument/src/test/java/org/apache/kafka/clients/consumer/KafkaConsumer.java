package org.apache.kafka.clients.consumer;

import org.apache.kafka.clients.consumer.internals.AsyncKafkaConsumer;
import org.apache.kafka.clients.consumer.internals.ClassicKafkaConsumer;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * The consumer of kafka-clients: 3.3–3.6 keep the group id in {@code groupId}; 3.7+ delegate to a
 * {@code ClassicKafkaConsumer} or an {@code AsyncKafkaConsumer} in {@code delegate}. {@code poll} returns the records
 * set with {@link #willReturn}; {@code commitSync} throws the error set with {@link #willFail}.
 */
public class KafkaConsumer<K, V> {

    private final Optional<String> groupId;
    private final Object delegate;
    private ConsumerRecords<K, V> next;
    private RuntimeException failure;

    private KafkaConsumer(Optional<String> groupId, Object delegate) {
        this.groupId = groupId;
        this.delegate = delegate;
    }

    /** @param shape {@code legacy} (3.3–3.6), {@code classic} or {@code async} (3.7+ delegates) */
    public static <K, V> KafkaConsumer<K, V> create(String shape, String group) {
        if ("classic".equals(shape)) {
            return new KafkaConsumer<K, V>(null, new ClassicKafkaConsumer<K, V>(group));
        } else if ("async".equals(shape)) {
            return new KafkaConsumer<K, V>(null, new AsyncKafkaConsumer<K, V>(group));
        }
        return new KafkaConsumer<K, V>(Optional.ofNullable(group), null);
    }

    public void willReturn(ConsumerRecords<K, V> records) {
        this.next = records;
    }

    public void willFail(RuntimeException failure) {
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
        if (failure != null) {
            throw failure;
        }
        return next;
    }

    public void commitSync() {
        commitSync(Duration.ofMillis(60000));
    }

    public void commitSync(Duration timeout) {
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
