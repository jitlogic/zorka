package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.DeliveryState;

/** Fake of {@code ClientDeliveryState} (one class for all outcomes). */
public class ClientDeliveryState implements DeliveryState {

    private final Type type;

    public ClientDeliveryState(Type type) {
        this.type = type;
    }

    @Override
    public Type getType() {
        return type;
    }

    /** The engine's form of a state (the real {@code asProtonType}). */
    static org.apache.qpid.protonj2.types.transport.DeliveryState asProtonType(DeliveryState s) {
        if (s == null) {
            return null;
        }
        String n = s.getType().name();
        return org.apache.qpid.protonj2.types.transport.DeliveryState.of(
            org.apache.qpid.protonj2.types.transport.DeliveryState.DeliveryStateType.valueOf(
                n.charAt(0) + n.substring(1).toLowerCase(java.util.Locale.ROOT)));
    }

    /** The client's form of an engine state (the real {@code fromProtonType}). */
    static DeliveryState fromProtonType(org.apache.qpid.protonj2.types.transport.DeliveryState s) {
        return s == null ? null
            : new ClientDeliveryState(Type.valueOf(s.getType().name().toUpperCase(java.util.Locale.ROOT)));
    }
}
