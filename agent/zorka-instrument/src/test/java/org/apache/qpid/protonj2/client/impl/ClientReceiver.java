package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.Delivery;
import org.apache.qpid.protonj2.client.DeliveryState;
import org.apache.qpid.protonj2.client.Receiver;

import java.util.concurrent.TimeUnit;

/**
 * Fake of {@code ClientReceiver}: {@code receive()} delegates to {@code receive(-1, MILLISECONDS)}; with
 * {@link #autoAccept} (ProtonJ2's default) the delivery is accepted inside the receive, not through the public
 * {@code Delivery} API.
 */
public class ClientReceiver extends ClientReceiverLinkType<Receiver> implements Receiver {

    public volatile boolean autoAccept = true;

    ClientReceiver(ClientConnection connection, String address, boolean dynamic) {
        super(connection, address, dynamic);
    }

    @Override
    public Delivery receive() {
        return receive(-1, TimeUnit.MILLISECONDS);
    }

    @Override
    public Delivery receive(long timeout, TimeUnit unit) {
        return tryReceive();
    }

    @Override
    public Delivery tryReceive() {
        ClientDelivery.Wire w = connection.dequeue(address);
        if (w == null) {
            return null;
        }
        ClientDelivery d = new ClientDelivery(this, w);
        if (autoAccept) {
            d.settleInternally(DeliveryState.accepted());
        }
        return d;
    }
}
