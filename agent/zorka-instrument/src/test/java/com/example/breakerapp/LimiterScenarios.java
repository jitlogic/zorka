package com.example.breakerapp;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.internal.SemaphoreBulkhead;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.internal.AtomicRateLimiter;
import io.github.resilience4j.ratelimiter.internal.SemaphoreBasedRateLimiter;

/** An application over the fakes of Resilience4j's limiters. */
public final class LimiterScenarios {

    private LimiterScenarios() {
    }

    public static Object bulkhead(String name, int maxConcurrentCalls) {
        return new SemaphoreBulkhead(name, maxConcurrentCalls);
    }

    /** A bulkhead made by the longest chain of constructors. */
    public static Object bulkhead(String name) {
        return new SemaphoreBulkhead(name);
    }

    public static Object tryAcquire(Object bulkhead) {
        return ((Bulkhead) bulkhead).tryAcquirePermission();
    }

    public static void acquire(Object bulkhead) {
        ((Bulkhead) bulkhead).acquirePermission();
    }

    public static void release(Object bulkhead) {
        ((Bulkhead) bulkhead).releasePermission();
    }

    /** An event consumer of the application. */
    public static void onDecision(Object bulkhead, Runnable consumer) {
        ((SemaphoreBulkhead) bulkhead).onDecision(consumer);
    }

    public static Object atomicRateLimiter(String name, int limit, boolean reservable) {
        return new AtomicRateLimiter(name, limit, reservable);
    }

    /** A rate limiter made by the longest chain of constructors. */
    public static Object atomicRateLimiter(String name) {
        return new AtomicRateLimiter(name);
    }

    public static Object semaphoreRateLimiter(String name, int limit) {
        return new SemaphoreBasedRateLimiter(name, limit);
    }

    public static Object permit(Object limiter) {
        return ((RateLimiter) limiter).acquirePermission();
    }

    public static Object reserve(Object limiter) {
        return ((RateLimiter) limiter).reservePermission();
    }

    public static Object reserve(Object limiter, int permits) {
        return ((RateLimiter) limiter).reservePermission(permits);
    }

    /** An event consumer of the application. */
    public static void onPermission(Object limiter, Runnable consumer) {
        ((AtomicRateLimiter) limiter).onDecision(consumer);
    }
}
