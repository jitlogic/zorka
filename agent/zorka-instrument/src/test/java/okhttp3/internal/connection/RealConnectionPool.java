package okhttp3.internal.connection;

import java.util.concurrent.TimeUnit;

/** Test stand-in for OkHttp's {@code RealConnectionPool}: the counts {@code ConnectionPool} delegates to. */
public final class RealConnectionPool {
    public volatile int idle = 1, total = 3;

    public RealConnectionPool(int maxIdleConnections, long keepAliveDuration, TimeUnit timeUnit) {
    }

    public int idleConnectionCount() {
        return idle;
    }

    public int connectionCount() {
        return total;
    }
}
