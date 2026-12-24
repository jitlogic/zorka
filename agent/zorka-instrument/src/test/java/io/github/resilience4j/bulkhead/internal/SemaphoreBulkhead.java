package io.github.resilience4j.bulkhead.internal;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;

import java.util.concurrent.Semaphore;

/**
 * Fake with the shape of the real semaphore bulkhead: chained constructors, {@code acquirePermission} through
 * {@code tryAcquirePermission}, an event published before the decision is returned, and metrics that are a private
 * inner class behind the public interface.
 */
public class SemaphoreBulkhead implements Bulkhead {

    private final String name;

    private final Semaphore semaphore;

    private Runnable eventConsumer;

    public SemaphoreBulkhead(String name) {
        this(name, 1);
    }

    public SemaphoreBulkhead(String name, int maxConcurrentCalls) {
        this(name, maxConcurrentCalls, null);
    }

    public SemaphoreBulkhead(String name, int maxConcurrentCalls, Runnable eventConsumer) {
        this.name = name;
        this.semaphore = new Semaphore(maxConcurrentCalls);
        this.eventConsumer = eventConsumer;
    }

    /** Stands for {@code getEventPublisher().onCallPermitted(...)} and {@code onCallRejected(...)}. */
    public void onDecision(Runnable consumer) {
        eventConsumer = consumer;
    }

    @Override
    public boolean tryAcquirePermission() {
        boolean permitted = semaphore.tryAcquire();
        if (eventConsumer != null) {
            eventConsumer.run();
        }
        return permitted;
    }

    @Override
    public void acquirePermission() {
        if (!tryAcquirePermission()) {
            throw new BulkheadFullException("Bulkhead '" + name + "' is full");
        }
    }

    @Override
    public void releasePermission() {
        semaphore.release();
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Metrics getMetrics() {
        return new BulkheadMetrics();
    }

    private final class BulkheadMetrics implements Metrics {

        @Override
        public int getAvailableConcurrentCalls() {
            return semaphore.availablePermits();
        }
    }
}
