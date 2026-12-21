package org.apache.pulsar.client.api;

import java.util.concurrent.TimeUnit;

/** Fake of the consumer API. */
public interface Consumer<T> {

    String getTopic();

    String getSubscription();

    Message<T> receive() throws PulsarClientException;

    Message<T> receive(int timeout, TimeUnit unit) throws PulsarClientException;

    Messages<T> batchReceive() throws PulsarClientException;

    void negativeAcknowledge(Message<?> message);

    void negativeAcknowledge(MessageId messageId);

    void negativeAcknowledge(Messages<?> messages);
}
