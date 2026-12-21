package okhttp3;

import okhttp3.internal.connection.RealConnectionPool;

import java.util.concurrent.TimeUnit;

/**
 * Test stand-in for OkHttp's final {@code ConnectionPool}: its constructors chain down to
 * {@code this(new RealConnectionPool(…))}, a {@code new} in the arguments of {@code this(…)}.
 */
public final class ConnectionPool {
    private final RealConnectionPool delegate;

    public ConnectionPool(RealConnectionPool delegate) {
        this.delegate = delegate;
    }

    public ConnectionPool(int maxIdleConnections, long keepAliveDuration, TimeUnit timeUnit) {
        this(new RealConnectionPool(maxIdleConnections, keepAliveDuration, timeUnit));
    }

    public ConnectionPool() {
        this(5, 5, TimeUnit.MINUTES);
    }

    public RealConnectionPool delegate() {
        return delegate;
    }

    public int idleConnectionCount() {
        return delegate.idleConnectionCount();
    }

    public int connectionCount() {
        return delegate.connectionCount();
    }
}
