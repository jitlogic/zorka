package org.apache.kafka.clients.consumer.internals;

import java.util.Optional;

/** The 3.7+ classic consumer delegate: the group id is its own field. */
public class ClassicKafkaConsumer<K, V> {

    private final Optional<String> groupId;

    public ClassicKafkaConsumer(String groupId) {
        this.groupId = Optional.ofNullable(groupId);
    }
}
