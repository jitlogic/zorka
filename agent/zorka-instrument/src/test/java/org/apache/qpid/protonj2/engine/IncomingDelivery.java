package org.apache.qpid.protonj2.engine;

import org.apache.qpid.protonj2.types.transport.DeliveryState;

/**
 * Fake of the engine's {@code IncomingDelivery}: the local state and settlement of one received message, changed
 * only on the connection's event loop.
 */
public class IncomingDelivery {

    private volatile DeliveryState state;
    private volatile boolean settled;

    public DeliveryState getState() {
        return state;
    }

    public boolean isSettled() {
        return settled;
    }

    /** The event loop applies a disposition. */
    public IncomingDelivery disposition(DeliveryState s, boolean settle) {
        if (s != null) {
            state = s;
        }
        settled |= settle;
        return this;
    }
}
