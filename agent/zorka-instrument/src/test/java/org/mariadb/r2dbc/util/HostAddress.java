package org.mariadb.r2dbc.util;

/** Fake of the configured address. */
public final class HostAddress {
    final String host;
    final int port;

    public HostAddress(String host, int port) {
        this.host = host;
        this.port = port;
    }
}
