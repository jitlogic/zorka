package io.r2dbc.postgresql.client;

/** Fake of the driver's host configuration. */
public final class SingleHostConfiguration {
    private final String host;
    private final int port;

    public SingleHostConfiguration(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }
}
