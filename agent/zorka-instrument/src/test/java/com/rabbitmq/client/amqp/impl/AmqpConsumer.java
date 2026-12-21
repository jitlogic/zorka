package com.rabbitmq.client.amqp.impl;

import com.rabbitmq.client.amqp.Consumer;
import com.rabbitmq.client.amqp.metrics.MetricsCollector;
import com.rabbitmq.qpid.protonj2.client.DeliveryState;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fake of the package-private {@code AmqpConsumer}: the handler runs on the delivering thread with a
 * {@link DeliveryContext} (whose private {@code settle} counts only the first settle) or, for a pre-settled
 * consumer, with a {@link PreSettledContext} (1.7.0), which has no consumer and no {@code settle}.
 */
final class AmqpConsumer implements Consumer {

    private final AmqpConnection connection;
    private final String queue;
    private final MessageHandler messageHandler;
    private final boolean preSettled;

    AmqpConsumer(AmqpConnection connection, String queue, MessageHandler messageHandler, boolean preSettled) {
        this.connection = connection;
        this.queue = queue;
        this.messageHandler = messageHandler;
        this.preSettled = preSettled;
    }

    void deliver(AmqpMessage message) {
        Context context = preSettled ? PreSettledContext.INSTANCE : new DeliveryContext(this, message);
        messageHandler.handle(context, message);
    }

    @Override
    public void close() {
    }

    /** Fake of {@code AmqpConsumer$DeliveryContext}. */
    private static final class DeliveryContext implements Context {
        private final AtomicBoolean settled = new AtomicBoolean(false);
        private final AmqpConsumer consumer;
        private final AmqpMessage message;

        private DeliveryContext(AmqpConsumer consumer, AmqpMessage message) {
            this.consumer = consumer;
            this.message = message;
        }

        @Override
        public void accept() {
            settle(DeliveryState.accepted(), MetricsCollector.ConsumeDisposition.ACCEPTED, "accept");
        }

        @Override
        public void discard() {
            settle(DeliveryState.rejected(), MetricsCollector.ConsumeDisposition.DISCARDED, "discard");
        }

        @Override
        public void requeue() {
            settle(DeliveryState.released(), MetricsCollector.ConsumeDisposition.REQUEUED, "requeue");
        }

        private void settle(DeliveryState state, MetricsCollector.ConsumeDisposition disposition, String label) {
            if (settled.compareAndSet(false, true)) {
                consumer.connection.settled.add(disposition.name());
                if (disposition == MetricsCollector.ConsumeDisposition.REQUEUED) {
                    consumer.connection.route("/queues/" + consumer.queue, message);
                }
            }
        }
    }

    /** Fake of 1.7.0's {@code AmqpConsumer$PreSettledContext}: nothing to settle. */
    private static final class PreSettledContext implements Context {
        static final PreSettledContext INSTANCE = new PreSettledContext();

        @Override
        public void accept() {
        }

        @Override
        public void discard() {
        }

        @Override
        public void requeue() {
        }
    }
}
