package org.springframework.amqp.rabbit.listener;

import com.rabbitmq.client.Channel;

/**
 * Fake of {@code SimpleMessageListenerContainer}: {@link #receiveAndExecute} stands for the container's consumer
 * thread taking what {@code BlockingQueueConsumer$InternalConsumer} enqueued and calling {@code executeListener}.
 */
public class SimpleMessageListenerContainer extends AbstractMessageListenerContainer {

    public void receiveAndExecute(Channel channel, Object data) {
        executeListener(channel, data);
    }
}
