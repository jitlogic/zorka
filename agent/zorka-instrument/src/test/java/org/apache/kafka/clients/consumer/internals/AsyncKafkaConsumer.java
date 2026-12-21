package org.apache.kafka.clients.consumer.internals;

import org.apache.kafka.clients.consumer.ConsumerGroupMetadata;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.metrics.Metrics;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The 3.7+ consumer of {@code group.protocol=consumer}: the group is in its group metadata only. One made with a
 * registry is hostile (see {@link KafkaConsumer}).
 */
public class AsyncKafkaConsumer<K, V> {

    private final AtomicReference<Optional<ConsumerGroupMetadata>> groupMetadata =
        new AtomicReference<Optional<ConsumerGroupMetadata>>(Optional.empty());
    private final Metrics metrics;
    private volatile boolean closed;
    private final boolean hostile;

    public AsyncKafkaConsumer(String groupId) {
        if (groupId != null) {
            groupMetadata.set(Optional.of(new ConsumerGroupMetadata(groupId)));
        }
        this.metrics = null;
        this.hostile = false;
    }

    public AsyncKafkaConsumer(Metrics metrics) {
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
