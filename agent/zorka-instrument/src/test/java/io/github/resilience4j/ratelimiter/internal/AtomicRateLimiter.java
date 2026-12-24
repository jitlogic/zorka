package io.github.resilience4j.ratelimiter.internal;

import io.github.resilience4j.ratelimiter.RateLimiter;

/**
 * Fake with the shape of the real atomic rate limiter: chained constructors, two separate decisions (neither calls
 * the other) with their event published before the answer, and a number of available permissions that is negative
 * while reservations wait. Its period never ends.
 */
public class AtomicRateLimiter implements RateLimiter {

    private final String name;

    private final boolean reservable;

    private int available;

    private Runnable eventConsumer;

    public AtomicRateLimiter(String name) {
        this(name, 1);
    }

    public AtomicRateLimiter(String name, int limit) {
        this(name, limit, false);
    }

    /** @param reservable whether a reservation beyond the limit waits for a later period, rather than fails */
    public AtomicRateLimiter(String name, int limit, boolean reservable) {
        this.name = name;
        this.available = limit;
        this.reservable = reservable;
    }

    /** Stands for {@code getEventPublisher().onSuccess(...)} and {@code onFailure(...)}. */
    public void onDecision(Runnable consumer) {
        eventConsumer = consumer;
    }

    @Override
    public boolean acquirePermission(final int permits) {
        boolean permitted = available >= permits;
        if (permitted) {
            available -= permits;
        }
        publish();
        return permitted;
    }

    @Override
    public long reservePermission(final int permits) {
        long nanosToWait = available >= permits ? 0 : reservable ? 1000000 : -1;
        if (nanosToWait >= 0) {
            available -= permits;
        }
        publish();
        return nanosToWait;
    }

    private void publish() {
        if (eventConsumer != null) {
            eventConsumer.run();
        }
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Metrics getMetrics() {
        return new AtomicRateLimiterMetrics();
    }

    public class AtomicRateLimiterMetrics implements Metrics {

        @Override
        public int getAvailablePermissions() {
            return available;
        }
    }
}
