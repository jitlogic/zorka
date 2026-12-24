package org.springframework.integration.handler;

import org.springframework.integration.context.IntegrationObjectSupport;
import org.springframework.messaging.Message;

import java.util.function.Supplier;

/** Fake of the base of all message handlers: declares {@code handleMessage}, which no handler overrides. */
public abstract class AbstractMessageHandler extends IntegrationObjectSupport {

    protected AbstractMessageHandler(Supplier<String> name, Supplier<String> type) {
        super(name, type);
    }

    public void handleMessage(Message<?> message) {
        handleMessageInternal(message);
    }

    protected abstract void handleMessageInternal(Message<?> message);
}
