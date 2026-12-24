package io.lettuce.core;

public class RedisURI {

    private final String host;
    private final int port;

    public RedisURI(String host, int port) {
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
