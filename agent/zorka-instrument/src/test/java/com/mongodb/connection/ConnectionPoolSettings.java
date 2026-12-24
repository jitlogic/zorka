package com.mongodb.connection;

/** Test stub named as the driver's pool settings. */
public class ConnectionPoolSettings {

    private final int maxSize;

    public ConnectionPoolSettings(int maxSize) {
        this.maxSize = maxSize;
    }

    public int getMaxSize() {
        return maxSize;
    }
}
