package io.github.resilience4j.circuitbreaker.internal;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fake with the calls between methods of the real one: it opens after {@code failures} failures; the result
 * {@code "failure"} is recorded as one, for the result {@code "broken"} the application's predicate throws.
 */
public final class CircuitBreakerStateMachine implements CircuitBreaker {

    private final String name;
    private final int failures;
    private final AtomicReference<CircuitBreakerState> stateReference;
    private Runnable transitionConsumer;

    private CircuitBreakerStateMachine(String name, int failures, State initial) {
        this.name = name;
        this.failures = failures;
        this.stateReference = new AtomicReference<CircuitBreakerState>(new CircuitBreakerState(initial));
    }

    public CircuitBreakerStateMachine(String name, int failures) {
        this(name, failures, State.CLOSED);
    }

    public CircuitBreakerStateMachine(String name) {
        this(name, 100);
    }

    @Override
    public void acquirePermission() {
        stateReference.get().acquirePermission();
    }

    @Override
    public boolean tryAcquirePermission() {
        return stateReference.get().permits();
    }

    @Override
    public void onSuccess(long duration, TimeUnit unit) {
        stateReference.get().onSuccess(duration, unit);
    }

    @Override
    public void onError(long duration, TimeUnit unit, Throwable throwable) {
        stateReference.get().onError(duration, unit, throwable);
    }

    @Override
    public void onResult(long duration, TimeUnit unit, Object result) {
        if ("broken".equals(result)) {
            throw new IllegalStateException("predicate");
        }
        if ("failure".equals(result)) {
            stateReference.get().onError(duration, unit, new RuntimeException("result"));
        } else {
            onSuccess(duration, unit);
        }
    }

    /** A permitted call that ends without an outcome; nothing to give back here. */
    @Override
    public void releasePermission() {
    }

    @Override
    public State getState() {
        return stateReference.get().state;
    }

    @Override
    public String getName() {
        return name;
    }

    /** Stands for {@code getEventPublisher().onStateTransition(...)}. */
    public void onStateTransition(Runnable consumer) {
        transitionConsumer = consumer;
    }

    public void reset() {
        stateReference.set(new CircuitBreakerState(State.CLOSED));
    }

    public void transitionToClosedState() {
        stateTransition(State.CLOSED);
    }

    public void transitionToOpenState() {
        stateTransition(State.OPEN);
    }

    public void transitionToOpenStateFor(Duration wait) {
        stateTransition(State.OPEN);
    }

    public void transitionToHalfOpenState() {
        stateTransition(State.HALF_OPEN);
    }

    public void transitionToDisabledState() {
        stateTransition(State.DISABLED);
    }

    public void transitionToMetricsOnlyState() {
        stateTransition(State.METRICS_ONLY);
    }

    public void transitionToForcedOpenState() {
        stateTransition(State.FORCED_OPEN);
    }

    private void stateTransition(State state) {
        if (getState() == State.DISABLED && state == State.HALF_OPEN) {
            throw new IllegalStateException("illegal transition");
        }
        stateReference.set(new CircuitBreakerState(state));
        // on the same thread, inside the transition, as the real one publishes its event
        if (transitionConsumer != null) {
            transitionConsumer.run();
        }
    }

    /** Has methods of the same names, as the real state classes do. */
    private final class CircuitBreakerState {

        private final State state;
        private int errors;

        CircuitBreakerState(State state) {
            this.state = state;
        }

        boolean permits() {
            return state != State.OPEN && state != State.FORCED_OPEN;
        }

        public void acquirePermission() {
            if (!permits()) {
                throw new CallNotPermittedException(CircuitBreakerStateMachine.this);
            }
        }

        public void onSuccess(long duration, TimeUnit unit) {
            if (state == State.HALF_OPEN) {
                transitionToClosedState();
            }
        }

        public void onError(long duration, TimeUnit unit, Throwable throwable) {
            if (++errors == failures && state == State.CLOSED) {
                transitionToOpenState();
            }
        }
    }
}
