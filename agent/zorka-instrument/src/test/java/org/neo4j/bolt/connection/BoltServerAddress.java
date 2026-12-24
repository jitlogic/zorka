package org.neo4j.bolt.connection;

/** Test stub of the bolt-connection server address (generation B). */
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
