package com.rabbitmq.client.amqp;

/** Fake of {@code com.rabbitmq.client.amqp.AmqpException} and the broker's {@code Rejected} outcome cause. */
public class AmqpException extends RuntimeException {

    public AmqpException(String message) {
        super(message);
    }

    /** The cause the client gives a publish the broker rejected. */
    public static class AmqpMessageRejectedException extends AmqpException {
        public AmqpMessageRejectedException(String message) {
            super(message);
        }
    }
}
