package com.example.pulsarapp;

import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.MessageListener;

/** A named-class client listener (lambdas are hidden classes the agent cannot transform). */
public class ClientListener implements MessageListener<String> {

    private final java.util.function.Consumer<Message<String>> handler;

    public ClientListener(java.util.function.Consumer<Message<String>> handler) {
        this.handler = handler;
    }

    @Override
    public void received(Consumer<String> consumer, Message<String> msg) {
        handler.accept(msg);
    }
}
