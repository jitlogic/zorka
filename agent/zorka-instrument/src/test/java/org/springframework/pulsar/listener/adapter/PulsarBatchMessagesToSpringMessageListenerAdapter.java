package org.springframework.pulsar.listener.adapter;

import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.springframework.pulsar.listener.Acknowledgement;
import org.springframework.pulsar.listener.PulsarBatchMessageListener;

import java.util.List;

/** Fake of the {@code @PulsarListener} batch adapter: the 2-argument call delegates to the 3-argument one. */
public class PulsarBatchMessagesToSpringMessageListenerAdapter<T> implements PulsarBatchMessageListener<T> {

    private final java.util.function.Consumer<Object> handler;

    public PulsarBatchMessagesToSpringMessageListenerAdapter(java.util.function.Consumer<Object> handler) {
        this.handler = handler;
    }

    @Override
    public void received(Consumer<T> consumer, Message<T> msg) {
        throw new UnsupportedOperationException("batch listener");
    }

    @Override
    public void received(Consumer<T> consumer, Message<T> msg, Acknowledgement acknowledgement) {
        throw new UnsupportedOperationException("batch listener");
    }

    @Override
    public void received(Consumer<T> consumer, List<Message<T>> msgs) {
        received(consumer, msgs, null);
    }

    @Override
    public void received(Consumer<T> consumer, List<Message<T>> msgs, Acknowledgement acknowledgement) {
        handler.accept(msgs);
    }
}
