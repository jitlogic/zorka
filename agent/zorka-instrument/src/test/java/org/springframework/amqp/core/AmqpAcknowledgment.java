package org.springframework.amqp.core;

/** Fake of {@code org.springframework.amqp.core.AmqpAcknowledgment}. */
public interface AmqpAcknowledgment {

    /** Fake of {@code AmqpAcknowledgment.Status}. */
    enum Status {
        ACCEPT, REJECT, REQUEUE
    }

    default void acknowledge() {
        acknowledge(Status.ACCEPT);
    }

    void acknowledge(Status status);
}
