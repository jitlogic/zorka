package com.rabbitmq.client;

import java.io.IOException;

/** Fake of {@code com.rabbitmq.client.DefaultConsumer}. */
public class DefaultConsumer implements Consumer {

    private final Channel channel;

    public DefaultConsumer(Channel channel) {
        this.channel = channel;
    }

    public Channel getChannel() {
        return channel;
    }

    @Override
    public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties, byte[] body)
        throws IOException {
        // no work to do
    }
}
