package org.eclipse.jetty.client;

/** Test stand-in for Jetty's {@code DuplexConnectionPool}: a constructor that chains to the abstract one. */
public class DuplexConnectionPool extends AbstractConnectionPool {

    public DuplexConnectionPool(Object destination, int maxConnections) {
        super(destination, maxConnections);
    }
}
