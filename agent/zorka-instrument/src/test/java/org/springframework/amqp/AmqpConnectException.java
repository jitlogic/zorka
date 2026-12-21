package org.springframework.amqp;

/** Fake of {@code org.springframework.amqp.AmqpConnectException}. */
public class AmqpConnectException extends RuntimeException {
    public AmqpConnectException(String message) {
        super(message);
    }
}
