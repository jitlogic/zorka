package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.Tracker;
import org.apache.qpid.protonj2.engine.OutgoingDelivery;

/** Fake of {@code ClientTracker} (the compiler's bridge methods stand for the real ones). */
public final class ClientTracker extends ClientTrackable<Tracker> implements Tracker {

    ClientTracker(ClientSender sender, OutgoingDelivery delivery) {
        super(sender, delivery);
    }

    @Override
    public ClientSender sender() {
        return sender;
    }

    @Override
    protected Tracker self() {
        return this;
    }

    /** The engine delivery, for the fake broker's outcome. */
    public OutgoingDelivery outgoing() {
        return delivery();
    }
}
