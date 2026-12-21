package org.springframework.amqp.rabbitmq.client.listener;

import com.rabbitmq.client.amqp.Consumer;
import com.rabbitmq.client.amqp.Message;

/**
 * Fake of spring-rabbitmq-client's {@code RabbitAmqpListenerContainer} (4.0.8–4.2.1): the client calls its named
 * {@link ConsumerMessageHandler}, which invokes the listener, accepts the delivery when it returned (auto-settle) and
 * otherwise catches the exception and requeues ({@link #defaultRequeue}) or discards it: no exception leaves
 * {@code handle}.
 */
public class RabbitAmqpListenerContainer {

    private final java.util.function.Consumer<Message> listener;
    private final boolean defaultRequeue;
    private final boolean autoSettle;

    public RabbitAmqpListenerContainer(java.util.function.Consumer<Message> listener, boolean defaultRequeue,
                                       boolean autoSettle) {
        this.listener = listener;
        this.defaultRequeue = defaultRequeue;
        this.autoSettle = autoSettle;
    }

    /** The handler the container registers with the client. */
    public Consumer.MessageHandler handler() {
        return new ConsumerMessageHandler();
    }

    private void doInvokeListener(Consumer.Context context, Message message) {
        listener.accept(message);
    }

    private void handleListenerError(Exception e, Consumer.Context context, Message message) {
        if (defaultRequeue) {
            context.requeue();
        } else {
            context.discard();
        }
    }

    /** Fake of {@code RabbitAmqpListenerContainer$ConsumerMessageHandler}. */
    private final class ConsumerMessageHandler implements Consumer.MessageHandler {
        @Override
        public void handle(Consumer.Context context, Message message) {
            invokeListener(context, message);
        }

        private void invokeListener(Consumer.Context context, Message message) {
            try {
                doInvokeListener(context, message);
                if (autoSettle) {
                    context.accept();
                }
            } catch (Exception e) {
                handleListenerError(e, context, message);
            }
        }
    }
}
