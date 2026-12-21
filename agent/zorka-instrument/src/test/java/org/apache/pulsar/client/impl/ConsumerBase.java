package org.apache.pulsar.client.impl;

import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.MessageId;
import org.apache.pulsar.client.api.Messages;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Fake consumer: receives from a queue the fake application fills; negative acknowledgements of a message or of a
 * batch delegate per message id, as the client does.
 */
public class ConsumerBase<T> implements Consumer<T> {

    public final Deque<Message<T>> queue = new ArrayDeque<Message<T>>();
    public final List<MessageId> nacked = new ArrayList<MessageId>();
    private final String topic;
    private final String subscription;

    public ConsumerBase(String topic, String subscription) {
        this.topic = topic;
        this.subscription = subscription;
    }

    @Override
    public String getTopic() {
        return topic;
    }

    @Override
    public String getSubscription() {
        return subscription;
    }

    @Override
    public Message<T> receive() {
        return queue.poll();
    }

    @Override
    public Message<T> receive(int timeout, TimeUnit unit) {
        return queue.poll();
    }

    @Override
    public Messages<T> batchReceive() {
        MessagesImpl<T> ret = new MessagesImpl<T>();
        while (!queue.isEmpty()) {
            ret.add(queue.poll());
        }
        return ret;
    }

    @Override
    public void negativeAcknowledge(Message<?> message) {
        negativeAcknowledge(message.getMessageId());
    }

    @Override
    public void negativeAcknowledge(MessageId messageId) {
        nacked.add(messageId);
    }

    @Override
    public void negativeAcknowledge(Messages<?> messages) {
        for (Message<?> m : messages) {
            negativeAcknowledge(m);
        }
    }
}
