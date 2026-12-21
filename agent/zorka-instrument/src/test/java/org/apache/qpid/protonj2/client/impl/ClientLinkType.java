package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.Link;
import org.apache.qpid.protonj2.client.exceptions.ClientException;

/**
 * Fake of {@code ClientLinkType}: {@code address()} (throws a {@link ClientException} when {@link #addressFails}),
 * the covariant {@code connection()} and the package-private {@code isDynamic()}.
 */
public abstract class ClientLinkType<L extends Link<L>> implements Link<L> {

    protected final ClientConnection connection;
    protected final String address;
    private final boolean dynamic;
    public volatile boolean addressFails;

    ClientLinkType(ClientConnection connection, String address, boolean dynamic) {
        this.connection = connection;
        this.address = address;
        this.dynamic = dynamic;
    }

    @Override
    public ClientConnection connection() {
        return connection;
    }

    @Override
    public String address() throws ClientException {
        if (addressFails) {
            throw new ClientException("link closed");
        }
        return address;
    }

    final boolean isDynamic() {
        return dynamic;
    }

    @Override
    public void close() {
    }
}
