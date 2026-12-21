package org.apache.qpid.protonj2.engine;

import org.apache.qpid.protonj2.client.DeliveryState;

import java.util.function.Consumer;

/**
 * Fake of the engine's {@code OutgoingDelivery}: the local and the remote peer's state and settlement of one sent
 * message. The fake broker calls {@link #remotelyUpdated}, which calls the handler the client registered, as the
 * engine does on its event loop; the client's own {@link #disposition} runs there too.
 */
public class OutgoingDelivery {

    private volatile boolean settled;
    private volatile DeliveryState state;
    private volatile boolean remotelySettled;
    private volatile DeliveryState remoteState;
    private Consumer<OutgoingDelivery> updated;

    public OutgoingDelivery deliveryStateUpdatedHandler(Consumer<OutgoingDelivery> handler) {
        this.updated = handler;
        return this;
    }

    public OutgoingDelivery() {
    }

    /** A delivery settled when it is sent ({@code AT_MOST_ONCE}). */
    public OutgoingDelivery(boolean settled) {
        this.settled = settled;
    }

    /** The local disposition: only on the event loop. */
    public OutgoingDelivery disposition(DeliveryState state, boolean settle) {
        this.state = state;
        if (settle) {
            settled = true;
        }
        return this;
    }

    public boolean isSettled() {
        return settled;
    }

    public DeliveryState getState() {
        return state;
    }

    public boolean isRemotelySettled() {
        return remotelySettled;
    }

    public DeliveryState getRemoteState() {
        return remoteState;
    }

    /** The peer's disposition frame arrived: state and settlement, then the client's handler. */
    public void remotelyUpdated(DeliveryState state, boolean settled) {
        remoteState = state;
        remotelySettled = settled;
        if (updated != null) {
            updated.accept(this);
        }
    }
}
