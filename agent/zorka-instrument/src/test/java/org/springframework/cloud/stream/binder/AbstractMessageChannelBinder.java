package org.springframework.cloud.stream.binder;

import org.springframework.integration.handler.AbstractMessageHandler;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;

import java.util.function.Consumer;

/**
 * Fake of the base of the Kafka and Rabbit binders. A producer binding is the {@code SendingHandler} it makes, a
 * consumer binding the inbound adapter that sends into the input channel.
 */
public abstract class AbstractMessageChannelBinder<C extends ConsumerProperties, P extends ProducerProperties>
    extends AbstractBinder<MessageChannel, C, P> {

    @Override
    public final Object doBindConsumer(String name, String group, MessageChannel inputChannel, C properties) {
        return createConsumerEndpoint(inputChannel);
    }

    @Override
    public final Object doBindProducer(String destination, MessageChannel outputChannel, P producerProperties) {
        Consumer<Message<?>> delegate = createProducerMessageHandler(destination);
        return new SendingHandler(delegate, false, new String[0], false);
    }

    /** A handler of no binding, which no real binder makes. */
    public final Object handlerOutsideABinding(Consumer<Message<?>> delegate) {
        return new SendingHandler(delegate, false, new String[0], false);
    }

    protected abstract Object createConsumerEndpoint(MessageChannel inputChannel);

    /** Runs inside the binding, before its handler is made. */
    protected abstract Consumer<Message<?>> createProducerMessageHandler(String destination);

    private final class SendingHandler extends AbstractMessageHandler {

        private final Consumer<Message<?>> delegate;

        private SendingHandler(Consumer<Message<?>> delegate, boolean embedHeaders, String[] headersToEmbed,
                               boolean useNativeEncoding) {
            // the binder gives its handler no name
            super(() -> null, () -> "message-handler");
            this.delegate = delegate;
        }

        @Override
        protected void handleMessageInternal(Message<?> message) {
            delegate.accept(message);
        }
    }
}
