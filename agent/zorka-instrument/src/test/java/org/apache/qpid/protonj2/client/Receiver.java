package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;

import java.util.concurrent.TimeUnit;

/** Fake of {@code org.apache.qpid.protonj2.client.Receiver}. */
public interface Receiver extends Link<Receiver> {
    Delivery receive() throws ClientException;

    Delivery receive(long timeout, TimeUnit unit) throws ClientException;

    Delivery tryReceive() throws ClientException;
}
