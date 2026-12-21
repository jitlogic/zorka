package org.springframework.pulsar.listener;

import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.MessageListener;

/** Fake of the record listener the container invokes. */
public interface PulsarRecordMessageListener<T> extends MessageListener<T> {

    void received(Consumer<T> consumer, Message<T> msg, Acknowledgement acknowledgement);
}
