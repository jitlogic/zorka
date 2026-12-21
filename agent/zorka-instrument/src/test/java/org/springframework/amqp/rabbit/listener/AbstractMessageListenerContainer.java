package org.springframework.amqp.rabbit.listener;

import com.rabbitmq.client.Channel;

import java.util.function.Consumer;

/**
 * Fake of {@code org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer}: {@code executeListener}
 * gets a {@code Message} or a {@code List<Message>} and calls the listener (here any {@code Consumer} of it).
 */
public abstract class AbstractMessageListenerContainer {

    public volatile Consumer<Object> listener;

    protected void executeListener(Channel channel, Object data) {
        if (listener != null) {
            listener.accept(data);
        }
    }
}
