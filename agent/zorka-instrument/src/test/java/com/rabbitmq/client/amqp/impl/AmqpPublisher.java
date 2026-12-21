package com.rabbitmq.client.amqp.impl;

import com.rabbitmq.client.amqp.AmqpException;
import com.rabbitmq.client.amqp.Message;
import com.rabbitmq.client.amqp.Publisher;

/**
 * Fake of the package-private {@code AmqpPublisher}: {@code publish} encodes the message (a copy of its properties
 * goes to the broker) or throws, then hands the outcome to the client's executor, where the settlement lambda
 * constructs a {@link DefaultContext} with the same message and calls the application's callback (0.8.0
 * {@code lambda$publish$3}, 1.7.0 {@code lambda$publish$4}).
 */
final class AmqpPublisher implements Publisher {

    private final AmqpConnection connection;
    private final String address;

    AmqpPublisher(AmqpConnection connection, String address) {
        this.connection = connection;
        this.address = address;
    }

    String address() {
        return address;
    }

    @Override
    public Message message() {
        return new AmqpMessage(new byte[0], false);
    }

    @Override
    public Message message(byte[] body) {
        return new AmqpMessage(body, false);
    }

    @Override
    public void publish(Message message, Callback callback) {
        AmqpMessage encoded = doSend((AmqpMessage) message);
        connection.executorService.execute(() -> {
            connection.awaitGate();
            Status status;
            Throwable cause;
            if (connection.failure != null) {
                status = Status.REJECTED;
                cause = connection.failure;
            } else {
                status = connection.outcome;
                cause = status == Status.REJECTED ? new AmqpException.AmqpMessageRejectedException("rejected") : null;
            }
            if (status == Status.ACCEPTED) {
                connection.route(encoded.to() != null ? encoded.to() : address, encoded);
            }
            DefaultContext context = new DefaultContext(message, status, cause);
            connection.contexts.add(context);
            callback.handle(context);
        });
    }

    private AmqpMessage doSend(AmqpMessage message) {
        if (connection.sendFailure != null) {
            throw connection.sendFailure;
        }
        AmqpMessage m = message.decoded();
        connection.wire.add(m.applicationProperties);
        return m;
    }

    @Override
    public void close() {
    }

    /** Fake of {@code AmqpPublisher$DefaultContext} with its private constructor. */
    private static final class DefaultContext implements Context {
        private final Message message;
        private final Status status;
        private final Throwable failureCause;

        private DefaultContext(Message message, Status status, Throwable failureCause) {
            this.message = message;
            this.status = status;
            this.failureCause = failureCause;
        }

        @Override
        public Message message() {
            return message;
        }

        @Override
        public Status status() {
            return status;
        }

        @Override
        public Throwable failureCause() {
            return failureCause;
        }
    }
}
