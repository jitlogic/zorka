package com.rabbitmq.client;

import java.io.IOException;

/** Fake of {@code com.rabbitmq.client.Consumer}: the delivery callback only. */
public interface Consumer {

    void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties, byte[] body)
        throws IOException;
}
