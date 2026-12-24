package io.github.resilience4j.ratelimiter;

/** Fake of the public interface of a rate limiter. */
public interface RateLimiter {

    boolean acquirePermission(int permits);

    default boolean acquirePermission() {
        return acquirePermission(1);
    }

    long reservePermission(int permits);

    default long reservePermission() {
        return reservePermission(1);
    }

    String getName();

    Metrics getMetrics();

    interface Metrics {

        int getAvailablePermissions();
    }
}
