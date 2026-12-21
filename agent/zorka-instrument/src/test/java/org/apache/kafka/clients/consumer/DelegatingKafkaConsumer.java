package org.apache.kafka.clients.consumer;

import org.apache.kafka.clients.consumer.internals.AsyncKafkaConsumer;
import org.apache.kafka.clients.consumer.internals.ClassicKafkaConsumer;

/**
 * The field layout of the 3.7+ {@code KafkaConsumer}: only {@code delegate}, a {@code ClassicKafkaConsumer} or an
 * {@code AsyncKafkaConsumer}, which holds {@code metrics} and {@code closed}.
 */
final class DelegatingKafkaConsumer<K, V> extends KafkaConsumer<K, V> {

    private final Object delegate;

    DelegatingKafkaConsumer(String shape, String group) {
        this.delegate = "async".equals(shape)
            ? new AsyncKafkaConsumer<K, V>(group) : new ClassicKafkaConsumer<K, V>(group);
    }

    DelegatingKafkaConsumer(ConsumerConfig config, String shape) {
        super(config, null, null);
        this.delegate = "async".equals(shape)
            ? new AsyncKafkaConsumer<K, V>(registryOf(config)) : new ClassicKafkaConsumer<K, V>(registryOf(config));
    }

    @Override
    public void close() {
        called();
    }
}
