package com.rabbitmq.qpid.protonj2.client;

/** Fake of the shaded ProtonJ2 {@code DeliveryState} the AMQP 1.0 client settles deliveries with. */
public interface DeliveryState {

    String type();

    static DeliveryState accepted() {
        return () -> "ACCEPTED";
    }

    static DeliveryState rejected() {
        return () -> "REJECTED";
    }

    static DeliveryState released() {
        return () -> "RELEASED";
    }
}
