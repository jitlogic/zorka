package org.neo4j.driver.internal;

/** Test stub of the driver's server address (generation A). */
public class BoltServerAddress {

    private final String host;
    private final int port;

    public BoltServerAddress(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }
}
