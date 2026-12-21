package org.apache.pulsar.client.impl;

import org.apache.pulsar.client.api.Message;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake producer: {@code sendAsync} keeps the message and callback; the fake application completes them as the
 * broker's receipt would. {@code wire} holds the properties as serialized at the end of {@code sendAsync}.
 */
public class ProducerImpl<T> extends ProducerBase<T> {

    public final List<MessageImpl<?>> sent = new ArrayList<MessageImpl<?>>();
    public final List<SendCallback> callbacks = new ArrayList<SendCallback>();

    public ProducerImpl(String topic) {
        super(topic);
    }

    public void sendAsync(Message<?> message, SendCallback callback) {
        sent.add((MessageImpl<?>) message);
        callbacks.add(callback);
    }

    public String getProducerName() {
        return "producer-" + topic;
    }

    /**
     * The completion of pulsar-client 4.2 ({@code ProducerImpl$OpSendMsg#sendComplete}): a
     * {@link DefaultSendMessageCallback} directly through its private {@code sendComplete(Throwable)}.
     */
    public static void opSendComplete(DefaultSendMessageCallback cb, Throwable e) {
        cb.sendComplete(e);
    }

    /**
     * A send callback in the shape of pulsar-client 4.x ({@code ProducerImpl$DefaultSendMessageCallback}): the public
     * {@code sendComplete(Throwable, OpSendMsgStats)} (the completion path of 4.0 and 4.1) delegates to a private
     * {@code sendComplete(Throwable)} (which 4.2 calls directly).
     */
    public static class DefaultSendMessageCallback extends ChainedCallback {

        public void sendComplete(Throwable e, OpSendMsgStats stats) {
            sendComplete(e);
        }

        private void sendComplete(Throwable e) {
            completeChain(e);
        }
    }
}
