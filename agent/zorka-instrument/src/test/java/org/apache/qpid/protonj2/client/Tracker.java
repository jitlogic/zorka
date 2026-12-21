package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;

import java.util.concurrent.Future;

/** Fake of {@code org.apache.qpid.protonj2.client.Tracker}. */
public interface Tracker {
    Sender sender();

    Tracker settle() throws ClientException;

    boolean settled();

    DeliveryState state();

    DeliveryState remoteState();

    boolean remoteSettled();

    Tracker disposition(DeliveryState state, boolean settle) throws ClientException;

    Future<Tracker> settlementFuture();

    Tracker awaitSettlement() throws ClientException;
}
