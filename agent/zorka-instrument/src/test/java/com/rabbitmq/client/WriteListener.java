package com.rabbitmq.client;

/** Fake of {@code com.rabbitmq.client.WriteListener} (amqp-client 5.37). */
public interface WriteListener {
    void done(boolean success, Throwable cause);
}
