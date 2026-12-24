package org.springframework.integration.endpoint;

import org.springframework.integration.context.IntegrationObjectSupport;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Fake of the base of message-driven adapters; {@code flow} stands for the output channel. */
public abstract class MessageProducerSupport extends IntegrationObjectSupport {

    private final Consumer<Message<?>> flow;

    protected MessageProducerSupport(Supplier<String> name, Supplier<String> type, Consumer<Message<?>> flow) {
        super(name, type);
        this.flow = flow;
    }

    /** Where the adapter sends to; a test that asks for one overrides this. */
    public MessageChannel getOutputChannel() {
        return null;
    }

    protected void sendMessage(Message<?> message) {
        flow.accept(message);
    }
}
