package io.github.resilience4j.circuitbreaker;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/** Fake of Resilience4j's interface: its states and the shape of its synchronous decorators. */
public interface CircuitBreaker {

    void acquirePermission();

    boolean tryAcquirePermission();

    void onSuccess(long duration, TimeUnit unit);

    void onError(long duration, TimeUnit unit, Throwable throwable);

    void onResult(long duration, TimeUnit unit, Object result);

    void releasePermission();

    State getState();

    String getName();

    /** The body of the lambda the real method returns: an {@code Error} is not handled. */
    static <T> Callable<T> decorateCallable(CircuitBreaker breaker, Callable<T> callable) {
        return () -> {
            breaker.acquirePermission();
            try {
                T result = callable.call();
                breaker.onResult(1, TimeUnit.NANOSECONDS, result);
                return result;
            } catch (Exception e) {
                breaker.onError(1, TimeUnit.NANOSECONDS, e);
                throw e;
            }
        };
    }

    default <T> T executeCallable(Callable<T> callable) throws Exception {
        return decorateCallable(this, callable).call();
    }

    enum State {
        DISABLED(3), METRICS_ONLY(5), CLOSED(0), OPEN(1), FORCED_OPEN(4), HALF_OPEN(2);

        private final int order;

        State(int order) {
            this.order = order;
        }

        public int getOrder() {
            return order;
        }
    }
}
