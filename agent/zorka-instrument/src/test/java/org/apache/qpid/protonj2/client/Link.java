package org.apache.qpid.protonj2.client;

import org.apache.qpid.protonj2.client.exceptions.ClientException;

/** Fake of {@code org.apache.qpid.protonj2.client.Link}. */
public interface Link<T extends Link<T>> extends AutoCloseable {
    Connection connection();

    String address() throws ClientException;

    @Override
    void close();
}
