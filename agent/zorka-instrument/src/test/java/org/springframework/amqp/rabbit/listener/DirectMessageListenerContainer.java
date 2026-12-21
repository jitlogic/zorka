package org.springframework.amqp.rabbit.listener;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.DefaultConsumer;
import com.rabbitmq.client.Envelope;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.util.Map;

/**
 * Fake of {@code DirectMessageListenerContainer}: its {@code SimpleConsumer} (an inner {@code DefaultConsumer})
 * converts the delivery and calls {@code executeListener} synchronously, on the connection's thread.
 */
public class DirectMessageListenerContainer extends AbstractMessageListenerContainer {

    /** Fake of {@code DirectMessageListenerContainer$SimpleConsumer}. */
    public class SimpleConsumer extends DefaultConsumer {
        private final String queue;

        public SimpleConsumer(Channel channel, String queue) {
            super(channel);
            this.queue = queue;
        }

        @Override
        public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties,
                                   byte[] body) {
            MessageProperties p = new MessageProperties();
            if (properties.getHeaders() != null) {
                for (Map.Entry<String, Object> e : properties.getHeaders().entrySet()) {
                    p.setHeader(e.getKey(), e.getValue());
                }
            }
            p.setMessageId(properties.getMessageId());
            p.setCorrelationId(properties.getCorrelationId());
            p.setReceivedExchange(envelope.getExchange());
            p.setReceivedRoutingKey(envelope.getRoutingKey());
            p.setDeliveryTag(envelope.getDeliveryTag());
            p.setConsumerQueue(queue);
            executeListener(getChannel(), new Message(body, p));
        }
    }

    public SimpleConsumer consumer(Channel channel, String queue) {
        return new SimpleConsumer(channel, queue);
    }
}
