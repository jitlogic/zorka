package io.github.resilience4j.kotlin.circuitbreaker;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import kotlin.jvm.functions.Function1;

import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

/**
 * Fake of the classes resilience4j-kotlin's {@code Flow<T>.circuitBreaker(...)} is compiled to, under their binary
 * names, with the calls on the breaker in their order.
 */
public final class FlowCircuitBreakerKt {

    private FlowCircuitBreakerKt() {
    }

    /** The {@code flow {}} block of the operator. */
    public static final class circuitBreaker$1 {

        private final CircuitBreaker breaker;
        /** Stands for the upstream and the collector, which {@code emitAll} runs. */
        private final Function1 emitAll;
        private boolean started;

        public circuitBreaker$1(CircuitBreaker breaker, Function1 emitAll) {
            this.breaker = breaker;
            this.emitAll = emitAll;
        }

        /** The first run; a later one only returns. */
        public final Object invokeSuspend(Object resumption) {
            if (started) {
                return null;
            }
            started = true;
            breaker.acquirePermission();
            Object emitted;
            try {
                emitted = emitAll.invoke(null);
            } catch (Throwable e) {
                new circuitBreaker$1$source$1(breaker).invokeSuspend(e);
                throw e;
            }
            if (emitted == CircuitBreakerKt.SUSPENDED) {
                return emitted;
            }
            new circuitBreaker$1$source$1(breaker).invokeSuspend(null);
            return null;
        }
    }

    /** The {@code onCompletion} block of the operator; it never suspends. */
    public static final class circuitBreaker$1$source$1 {

        private final CircuitBreaker breaker;

        public circuitBreaker$1$source$1(CircuitBreaker breaker) {
            this.breaker = breaker;
        }

        /** @param failure what the flow failed with; null when it completed */
        public final Object invokeSuspend(Object failure) {
            if (failure instanceof CancellationException) {
                breaker.releasePermission();
            } else if (failure != null) {
                breaker.onError(1, TimeUnit.NANOSECONDS, (Throwable) failure);
            } else {
                breaker.onSuccess(1, TimeUnit.NANOSECONDS);
            }
            return null;
        }
    }
}
