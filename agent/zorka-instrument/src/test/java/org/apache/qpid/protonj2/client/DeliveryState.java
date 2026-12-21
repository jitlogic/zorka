package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.impl.ClientDeliveryState;

/** Fake of {@code org.apache.qpid.protonj2.client.DeliveryState}. */
public interface DeliveryState {

    /** Fake of {@code DeliveryState.Type}. */
    enum Type {
        ACCEPTED, REJECTED, MODIFIED, RELEASED, TRANSACTIONAL
    }

    Type getType();

    static DeliveryState accepted() {
        return new ClientDeliveryState(Type.ACCEPTED);
    }

    static DeliveryState released() {
        return new ClientDeliveryState(Type.RELEASED);
    }

    static DeliveryState rejected(String condition, String description) {
        return new ClientDeliveryState(Type.REJECTED);
    }

    static DeliveryState modified(boolean deliveryFailed, boolean undeliverableHere) {
        return new ClientDeliveryState(Type.MODIFIED);
    }
}
