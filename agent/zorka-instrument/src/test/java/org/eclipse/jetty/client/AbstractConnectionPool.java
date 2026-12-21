package org.eclipse.jetty.client;

/**
 * Test stand-in for Jetty's {@code AbstractConnectionPool} (same name in 11 and 12): the private field
 * {@code destination} (an {@code HttpDestination} of either namespace) and the counts.
 */
public abstract class AbstractConnectionPool {
    private final Object destination;
    private final int maxConnections;
    public volatile int active = 2, idle = 1;

    protected AbstractConnectionPool(Object destination, int maxConnections) {
        this.destination = destination;
        this.maxConnections = maxConnections;
    }

    public int getActiveConnectionCount() {
        return active;
    }

    public int getIdleConnectionCount() {
        return idle;
    }

    public int getMaxConnectionCount() {
        return maxConnections;
    }
}
