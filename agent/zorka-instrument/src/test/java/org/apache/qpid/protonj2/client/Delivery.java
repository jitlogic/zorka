package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;

/** Fake of {@code org.apache.qpid.protonj2.client.Delivery}. */
public interface Delivery {
    Receiver receiver();

    <E> Message<E> message() throws ClientException;

    Delivery accept() throws ClientException;

    Delivery release() throws ClientException;

    Delivery reject(String condition, String description) throws ClientException;

    Delivery modified(boolean deliveryFailed, boolean undeliverableHere) throws ClientException;

    Delivery disposition(DeliveryState state, boolean settle) throws ClientException;

    Delivery settle() throws ClientException;

    boolean settled() throws ClientException;

    DeliveryState state() throws ClientException;
}
