package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.Link;
import org.apache.qpid.protonj2.client.exceptions.ClientException;
import org.apache.qpid.protonj2.engine.IncomingDelivery;
import org.apache.qpid.protonj2.types.transport.DeliveryState;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake of {@code ClientReceiverLinkType}: {@link #disposition} hands the change to the connection's event loop and
 * returns at once, as the real one does ({@code executor.execute(...)}); the fake's event loop runs when the test
 * calls {@link #runEventLoop()}, so a delivery's {@code state()} is still the old one when the application's
 * {@code accept()}/{@code release()} returns.
 */
public abstract class ClientReceiverLinkType<R extends Link<R>> extends ClientLinkType<R> {

    private final List<Runnable> eventLoop = new ArrayList<Runnable>();

    ClientReceiverLinkType(ClientConnection connection, String address, boolean dynamic) {
        super(connection, address, dynamic);
    }

    void disposition(final IncomingDelivery delivery, final DeliveryState state, final boolean settle)
            throws ClientException {
        synchronized (eventLoop) {
            eventLoop.add(() -> delivery.disposition(state, settle));
        }
    }

    /** Runs what the event loop has queued (test access). */
    public void runEventLoop() {
        List<Runnable> tasks;
        synchronized (eventLoop) {
            tasks = new ArrayList<Runnable>(eventLoop);
            eventLoop.clear();
        }
        for (Runnable t : tasks) {
            t.run();
        }
    }
}
