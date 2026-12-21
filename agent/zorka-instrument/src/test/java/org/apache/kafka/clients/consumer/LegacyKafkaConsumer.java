package org.apache.kafka.clients.consumer;

import org.apache.kafka.common.metrics.Metrics;

import java.util.Optional;

/** The field layout of the 3.3–3.6 {@code KafkaConsumer}: {@code groupId}, {@code metrics}, {@code closed}. */
final class LegacyKafkaConsumer<K, V> extends KafkaConsumer<K, V> {

    private final Optional<String> groupId;
    private final Metrics metrics;
    private volatile boolean closed;

    LegacyKafkaConsumer(String group) {
        this.groupId = Optional.ofNullable(group);
        this.metrics = null;
    }

    LegacyKafkaConsumer(ConsumerConfig config) {
        super(config, null, null);
        this.groupId = null;
        this.metrics = registryOf(config);
    }

    @Override
    public void close() {
        called();
        closed = true;
    }
}
