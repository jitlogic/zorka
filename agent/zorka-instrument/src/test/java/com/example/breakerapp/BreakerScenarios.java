package com.example.breakerapp;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.internal.CircuitBreakerStateMachine;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.internal.RetryImpl;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/** An application over the Resilience4j fakes. */
public final class BreakerScenarios {

    private BreakerScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    /** @return a breaker that opens after so many failures */
    public static Object breaker(String name, int failures) {
        return new CircuitBreakerStateMachine(name, failures);
    }

    /** A breaker made by the longest chain of constructors. */
    public static Object breaker(String name) {
        return new CircuitBreakerStateMachine(name);
    }

    /** The body protected by the breaker. */
    public static Object protect(Object breaker, Callable<?> body) throws Exception {
        return ((CircuitBreaker) breaker).executeCallable(body);
    }

    public static void acquire(Object breaker) {
        ((CircuitBreaker) breaker).acquirePermission();
    }

    public static Object tryAcquire(Object breaker) {
        return ((CircuitBreaker) breaker).tryAcquirePermission();
    }

    public static void succeed(Object breaker) {
        ((CircuitBreaker) breaker).onSuccess(1, TimeUnit.NANOSECONDS);
    }

    public static void fail(Object breaker, Throwable failure) {
        ((CircuitBreaker) breaker).onError(1, TimeUnit.NANOSECONDS, failure);
    }

    public static void result(Object breaker, Object result) {
        ((CircuitBreaker) breaker).onResult(1, TimeUnit.NANOSECONDS, result);
    }

    /** An event consumer of the application. */
    public static void onTransition(Object breaker, Runnable consumer) {
        ((CircuitBreakerStateMachine) breaker).onStateTransition(consumer);
    }

    public static Object transition(Object breaker, String target) {
        CircuitBreakerStateMachine machine = (CircuitBreakerStateMachine) breaker;
        switch (target) {
            case "closed":
                machine.transitionToClosedState();
                break;
            case "open":
                machine.transitionToOpenState();
                break;
            case "open for":
                machine.transitionToOpenStateFor(Duration.ofSeconds(1));
                break;
            case "half_open":
                machine.transitionToHalfOpenState();
                break;
            case "disabled":
                machine.transitionToDisabledState();
                break;
            case "metrics_only":
                machine.transitionToMetricsOnlyState();
                break;
            case "forced_open":
                machine.transitionToForcedOpenState();
                break;
            default:
                machine.reset();
        }
        return machine.getState().name();
    }

    /** A Retry of three attempts. */
    public static Object retry(String name, boolean failAfterMaxAttempts, Runnable onSuccess) {
        return new RetryImpl(name, 3, failAfterMaxAttempts, onSuccess);
    }

    /** The body retried. */
    public static Object retried(Object retry, Callable<?> body) throws Exception {
        return Retry.decorateCallable((Retry) retry, body).call();
    }

    /** As the decorators of a {@code Supplier} do it: the failures of three attempts that throw. */
    public static void retriedSupplier(Object retry, RuntimeException failure) {
        Retry.Context context = ((Retry) retry).context();
        for (int i = 0; i < 3; i++) {
            context.onRuntimeError(failure);
        }
    }
}
