package org.springframework.amqp.core;

/** Fake of {@code org.springframework.amqp.core.MessageListener}. */
public interface MessageListener {
    void onMessage(Message message);
}
