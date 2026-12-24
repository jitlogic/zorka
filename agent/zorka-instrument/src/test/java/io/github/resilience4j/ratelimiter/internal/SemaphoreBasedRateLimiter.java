package io.github.resilience4j.ratelimiter.internal;

import io.github.resilience4j.ratelimiter.RateLimiter;

import java.util.concurrent.Semaphore;

/** Fake with the shape of the real semaphore rate limiter, which cannot reserve. Its period never ends. */
public class SemaphoreBasedRateLimiter implements RateLimiter {

    private final String name;

    private final Semaphore semaphore;

    public SemaphoreBasedRateLimiter(final String name) {
        this(name, 1);
    }

    public SemaphoreBasedRateLimiter(final String name, final int limit) {
        this.name = name;
        this.semaphore = new Semaphore(limit);
    }

    @Override
    public boolean acquirePermission(int permits) {
        return semaphore.tryAcquire(permits);
    }

    @Override
    public long reservePermission() {
        throw new UnsupportedOperationException("Reserving permissions is not supported");
    }

    @Override
    public long reservePermission(int permits) {
        throw new UnsupportedOperationException("Reserving permissions is not supported");
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Metrics getMetrics() {
        return new SemaphoreBasedRateLimiterMetrics();
    }

    private final class SemaphoreBasedRateLimiterMetrics implements Metrics {

        @Override
        public int getAvailablePermissions() {
            return semaphore.availablePermits();
        }
    }
}
