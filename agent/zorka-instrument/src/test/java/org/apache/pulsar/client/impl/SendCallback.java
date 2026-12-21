package org.apache.pulsar.client.impl;

import org.apache.pulsar.client.api.MessageId;

import java.util.concurrent.CompletableFuture;

/**
 * Fake of the client's send callback; {@code sendComplete} is declared by the implementations in the shape of their
 * client version (3.1: {@code (Exception)}, 4.x: {@code (Throwable, OpSendMsgStats)}).
 */
public interface SendCallback {

    SendCallback getNextSendCallback();

    MessageImpl<?> getNextMessage();

    CompletableFuture<MessageId> getFuture();

    void addCallback(MessageImpl<?> msg, SendCallback scb);
}
