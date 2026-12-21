package org.apache.kafka.clients.consumer.internals;

import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.metrics.Metrics;

import java.util.Optional;

/**
 * The 3.7+ classic consumer delegate: the group id is its own field. One made with a registry is hostile (see
 * {@link KafkaConsumer}).
 */
public class ClassicKafkaConsumer<K, V> {

    private final Optional<String> groupId;
    private final Metrics metrics;
    private volatile boolean closed;
    private final boolean hostile;

    public ClassicKafkaConsumer(String groupId) {
        this.groupId = Optional.ofNullable(groupId);
        this.metrics = null;
        this.hostile = false;
    }

    public ClassicKafkaConsumer(Metrics metrics) {
        this.groupId = Optional.empty();
        this.metrics = metrics;
        this.hostile = true;
    }

    private void called() {
        if (hostile) {
            KafkaConsumer.HOSTILE_CALLS.incrementAndGet();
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

    public void close() {
        called();
        closed = true;
    }
}
