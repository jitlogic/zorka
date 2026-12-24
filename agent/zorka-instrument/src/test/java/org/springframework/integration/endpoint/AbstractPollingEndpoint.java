package org.springframework.integration.endpoint;

import org.springframework.integration.context.IntegrationObjectSupport;
import org.springframework.messaging.Message;

import java.util.function.Supplier;

/** Fake of the base of pollers: {@link #poll} is one round of the poller task with {@code maxMessagesPerPoll = 1}. */
public abstract class AbstractPollingEndpoint extends IntegrationObjectSupport {

    protected AbstractPollingEndpoint(Supplier<String> name, Supplier<String> type) {
        super(name, type);
    }

    public Message<?> poll() {
        return pollForMessage();
    }

    private Message<?> pollForMessage() {
        Message<?> message = receiveMessage();
        if (message != null) {
            handleMessage(message);
        }
        return message;
    }

    protected abstract Message<?> receiveMessage();

    protected abstract void handleMessage(Message<?> message);
}
