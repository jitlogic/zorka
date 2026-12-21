package org.springframework.rabbit.stream.producer;

import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.Producer;
import com.rabbitmq.stream.codec.QpidProtonCodec;
import com.rabbitmq.stream.codec.WrapperMessageBuilder;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Fake of {@code RabbitStreamTemplate}: {@code send(Spring Message)} converts and calls the private
 * {@code observeSend}, which calls {@code Producer.send} with a handler completing the returned future (a lambda,
 * as in Spring).
 */
public class RabbitStreamTemplate {

    private final String streamName;
    private final Producer producer;
    private final boolean qpidCodec;

    /** When set, a send fails before the producer is reached, through the returned future (as a down locator). */
    public volatile RuntimeException failure;

    public RabbitStreamTemplate(String streamName, Producer producer, boolean qpidCodec) {
        this.streamName = streamName;
        this.producer = producer;
        this.qpidCodec = qpidCodec;
    }

    public CompletableFuture<Boolean> send(org.springframework.amqp.core.Message message) {
        Map<String, Object> props = new LinkedHashMap<String, Object>(message.getMessageProperties().getHeaders());
        String id = message.getMessageProperties().getMessageId();
        Message m = qpidCodec ? QpidProtonCodec.wrap(props, id) : WrapperMessageBuilder.simple(props, id);
        return observeSend(m);
    }

    public CompletableFuture<Boolean> send(Message message) {
        return observeSend(message);
    }

    private CompletableFuture<Boolean> observeSend(Message message) {
        CompletableFuture<Boolean> future = new CompletableFuture<Boolean>();
        if (failure != null) {
            future.completeExceptionally(failure);
            return future;
        }
        producer.send(message, status -> future.complete(status.isConfirmed()));
        return future;
    }
}
