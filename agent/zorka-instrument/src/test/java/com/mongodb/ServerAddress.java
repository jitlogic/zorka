package com.mongodb;

/** Test stub named as the driver's server address. */
public class ServerAddress {

    private final String host;
    private final int port;

    public ServerAddress(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    @Override
    public String toString() {
        return host + ":" + port;
    }
}
