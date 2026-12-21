package org.springframework.pulsar.listener.adapter;

import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.springframework.pulsar.listener.Acknowledgement;
import org.springframework.pulsar.listener.PulsarAcknowledgingMessageListener;

/** Fake of the {@code @PulsarListener} record adapter: the 2-argument call delegates to the 3-argument one. */
public class PulsarRecordMessageToSpringMessageListenerAdapter<T> implements PulsarAcknowledgingMessageListener<T> {

    private final java.util.function.Consumer<Object> handler;

    public PulsarRecordMessageToSpringMessageListenerAdapter(java.util.function.Consumer<Object> handler) {
        this.handler = handler;
    }

    @Override
    public void received(Consumer<T> consumer, Message<T> msg) {
        received(consumer, msg, null);
    }

    @Override
    public void received(Consumer<T> consumer, Message<T> msg, Acknowledgement acknowledgement) {
        handler.accept(msg);
    }
}
