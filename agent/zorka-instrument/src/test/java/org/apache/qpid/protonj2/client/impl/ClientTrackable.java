package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.DeliveryState;
import org.apache.qpid.protonj2.client.exceptions.ClientException;
import org.apache.qpid.protonj2.engine.OutgoingDelivery;

import java.util.concurrent.CompletableFuture;

/**
 * Fake of {@code ClientTrackable}, in the shape of protonj2-client 1.1.0/1.4.0: the remote update path is the private
 * {@code processDeliveryUpdated}, registered as the engine delivery's handler; {@code settle()} and
 * {@code disposition(...)} are the application's local settlement. As in the client, these only queue the change of
 * the engine delivery on the sender's event loop ({@link ClientSender#runEventLoop}) and complete the settlement
 * future before they return; {@code settled()} and {@code state()} read the engine delivery, so they change only when
 * the event loop runs. {@link #remoteStateFails} makes {@code remoteState()} throw, as a hostile tracker.
 */
public abstract class ClientTrackable<T> {

    protected final ClientSender sender;
    protected final OutgoingDelivery delivery;
    private volatile boolean remotelySettled;
    private volatile DeliveryState remoteDeliveryState;
    private CompletableFuture<T> remoteSettlementFuture;
    public volatile boolean remoteStateFails;

    ClientTrackable(ClientSender sender, OutgoingDelivery delivery) {
        this.sender = sender;
        this.delivery = delivery;
        delivery.deliveryStateUpdatedHandler(this::processDeliveryUpdated);
    }

    protected abstract T self();

    OutgoingDelivery delivery() {
        return delivery;
    }

    public synchronized DeliveryState state() {
        return delivery.getState();
    }

    public DeliveryState remoteState() {
        if (remoteStateFails) {
            throw new IllegalStateException("tracker closed");
        }
        return remoteDeliveryState;
    }

    public boolean remoteSettled() {
        return remotelySettled;
    }

    public T disposition(DeliveryState state, boolean settle) throws ClientException {
        sender.disposition(delivery, state, settle);
        if (settle) {
            synchronized (this) {
                future().complete(self());
            }
        }
        return self();
    }

    public T settle() throws ClientException {
        sender.disposition(delivery, null, true);
        synchronized (this) {
            future().complete(self());
        }
        return self();
    }

    public synchronized boolean settled() {
        return delivery.isSettled();
    }

    public synchronized CompletableFuture<T> settlementFuture() {
        CompletableFuture<T> f = future();
        if (delivery.isSettled() || remoteSettled()) {
            f.complete(self());
        }
        return f;
    }

    public T awaitSettlement() throws ClientException {
        return self();
    }

    private CompletableFuture<T> future() {
        if (remoteSettlementFuture == null) {
            remoteSettlementFuture = new CompletableFuture<T>();
        }
        return remoteSettlementFuture;
    }

    private void processDeliveryUpdated(OutgoingDelivery d) {
        remoteDeliveryState = d.getRemoteState();
        if (d.isRemotelySettled()) {
            remotelySettled = true;
            synchronized (this) {
                future().complete(self());
            }
        }
    }
}
