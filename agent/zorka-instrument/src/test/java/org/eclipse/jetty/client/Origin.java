package org.eclipse.jetty.client;

/** Test stand-in for Jetty's {@code Origin} (11 and 12): scheme, host and port. */
public final class Origin {
    private final String scheme;
    private final String host;
    private final int port;

    public Origin(String scheme, String host, int port) {
        this.scheme = scheme;
        this.host = host;
        this.port = port;
    }

    public String asString() {
        return scheme + "://" + host + ":" + port;
    }
}
