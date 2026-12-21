package com.rabbitmq.client;

import java.io.IOException;

/** Fake of {@code com.rabbitmq.client.DeliverCallback}. */
public interface DeliverCallback {
    void handle(String consumerTag, Delivery message) throws IOException;
}
