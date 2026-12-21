package org.apache.kafka.clients.consumer.internals;

import org.apache.kafka.clients.consumer.ConsumerGroupMetadata;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/** The 3.7+ consumer of {@code group.protocol=consumer}: the group is in its group metadata only. */
public class AsyncKafkaConsumer<K, V> {

    private final AtomicReference<Optional<ConsumerGroupMetadata>> groupMetadata =
        new AtomicReference<Optional<ConsumerGroupMetadata>>(Optional.empty());

    public AsyncKafkaConsumer(String groupId) {
        if (groupId != null) {
            groupMetadata.set(Optional.of(new ConsumerGroupMetadata(groupId)));
        }
    }
}
