package io.r2dbc.pool;

/** Fake of r2dbc-pool: the name is package-private there too. */
public class ConnectionPoolConfiguration {
    private final String name;
    private final int maxSize;

    public ConnectionPoolConfiguration(String name, int maxSize) {
        this.name = name;
        this.maxSize = maxSize;
    }

    String getName() {
        return name;
    }

    int getMaxSize() {
        return maxSize;
    }
}
