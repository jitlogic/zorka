package io.github.resilience4j.bulkhead;

/** Fake of the public interface of a bulkhead. */
public interface Bulkhead {

    boolean tryAcquirePermission();

    void acquirePermission();

    void releasePermission();

    String getName();

    Metrics getMetrics();

    interface Metrics {

        int getAvailableConcurrentCalls();
    }
}
