package com.jitlogic.zorka.samples.orders;

/** The outcome of an order; {@code reason} is set for rejected ones only. */
public record Receipt(String orderId, Status status, String reason) {

    public enum Status {
        ACCEPTED, REJECTED
    }

    static Receipt accepted(String orderId) {
        return new Receipt(orderId, Status.ACCEPTED, null);
    }

    static Receipt rejected(String orderId, String reason) {
        return new Receipt(orderId, Status.REJECTED, reason);
    }
}
