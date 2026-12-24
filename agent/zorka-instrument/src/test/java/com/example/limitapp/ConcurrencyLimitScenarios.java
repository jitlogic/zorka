package com.example.limitapp;

import org.springframework.resilience.annotation.ConcurrencyLimitBeanPostProcessor;
import org.springframework.util.ConcurrencyThrottleSupport;

import java.util.concurrent.Callable;

/** An application over the {@code @ConcurrencyLimit} fakes. */
public final class ConcurrencyLimitScenarios {

    private ConcurrencyLimitScenarios() {
    }

    /** The throttle of an annotated method or class. */
    public static Object throttle(int limit, String identifier) {
        return ConcurrencyLimitBeanPostProcessor.interceptor(limit, identifier, false);
    }

    /** The throttle of {@code policy = REJECT}. */
    public static Object rejectingThrottle(int limit, String identifier) {
        return ConcurrencyLimitBeanPostProcessor.interceptor(limit, identifier, true);
    }

    /** The body as a call of the limited method. */
    public static Object limited(Object throttle, Callable<?> body) throws Exception {
        return ConcurrencyLimitBeanPostProcessor.invoke((ConcurrencyThrottleSupport) throttle, body);
    }

    /** A call that finds the only permit taken and gets it after {@code millis}. */
    public static Object afterWait(Object throttle, long millis, Callable<?> body) throws Exception {
        ConcurrencyThrottleSupport support = (ConcurrencyThrottleSupport) throttle;
        support.occupy();
        Thread caller = Thread.currentThread();
        Thread other = new Thread(() -> {
            try {
                long deadline = System.nanoTime() + 5_000_000_000L;
                while (caller.getState() != Thread.State.WAITING && System.nanoTime() < deadline) {
                    Thread.sleep(1);
                }
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            support.free();
        });
        other.start();
        try {
            return limited(throttle, body);
        } finally {
            other.join();
        }
    }

    /** A call while the only permit is taken. */
    public static Object whileTaken(Object throttle, Callable<?> body) throws Exception {
        ConcurrencyThrottleSupport support = (ConcurrencyThrottleSupport) throttle;
        support.occupy();
        try {
            return limited(throttle, body);
        } finally {
            support.free();
        }
    }

    /** A call of a throttle that has no name, as that of an executor. */
    public static void unnamed(int limit) {
        new Unnamed(limit).call();
    }

    private static final class Unnamed extends ConcurrencyThrottleSupport {

        Unnamed(int limit) {
            setConcurrencyLimit(limit);
        }

        void call() {
            beforeAccess();
            afterAccess();
        }
    }
}
