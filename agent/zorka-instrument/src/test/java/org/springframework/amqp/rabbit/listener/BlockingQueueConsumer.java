package org.springframework.amqp.rabbit.listener;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.DefaultConsumer;
import com.rabbitmq.client.Envelope;

import java.util.ArrayList;
import java.util.List;

/** Fake of {@code BlockingQueueConsumer}: its {@code InternalConsumer} only enqueues (SMLC). */
public class BlockingQueueConsumer {

    /** Fake of {@code BlockingQueueConsumer$InternalConsumer}. */
    public static class InternalConsumer extends DefaultConsumer {
        public final List<byte[]> queue = new ArrayList<byte[]>();

        public InternalConsumer() {
            this(null);
        }

        public InternalConsumer(Channel channel) {
            super(channel);
        }

        @Override
        public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties,
                                   byte[] body) {
            queue.add(body);
        }
    }
}
