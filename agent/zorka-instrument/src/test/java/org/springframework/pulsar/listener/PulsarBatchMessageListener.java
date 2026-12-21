package org.springframework.pulsar.listener;

import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;

import java.util.List;

/** Fake of the batch listener the container invokes. */
public interface PulsarBatchMessageListener<T> extends PulsarRecordMessageListener<T> {

    void received(Consumer<T> consumer, List<Message<T>> msgs);

    void received(Consumer<T> consumer, List<Message<T>> msgs, Acknowledgement acknowledgement);
}
