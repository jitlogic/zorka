package org.springframework.web.reactive.socket;

import java.net.InetSocketAddress;
import java.net.URI;

/** Test stub under Spring's name. */
public class HandshakeInfo {

    private final URI uri;
    private final InetSocketAddress remoteAddress;

    /** A client's: no remote address, as Spring's four-argument constructor. */
    public HandshakeInfo(URI uri) {
        this(uri, null);
    }

    /** A server's, with the address of the client. */
    public HandshakeInfo(URI uri, InetSocketAddress remoteAddress) {
        this.uri = uri;
        this.remoteAddress = remoteAddress;
    }

    public InetSocketAddress getRemoteAddress() {
        return remoteAddress;
    }

    public URI getUri() {
        return uri;
    }
}
