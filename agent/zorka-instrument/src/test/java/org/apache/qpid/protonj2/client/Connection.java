package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;

/** Fake of {@code org.apache.qpid.protonj2.client.Connection}. */
public interface Connection extends AutoCloseable {
    Sender openSender(String address) throws ClientException;

    Sender openAnonymousSender() throws ClientException;

    Receiver openReceiver(String address) throws ClientException;

    Receiver openDynamicReceiver() throws ClientException;

    @Override
    void close();
}
