package io.github.resilience4j.kotlin.circuitbreaker;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;

import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

/**
 * Fake of the class resilience4j-kotlin's {@code CircuitBreaker.kt} is compiled to, with the calls on the breaker in
 * their order: a resumption enters {@code executeSuspendFunction} again, on its thread, with a null breaker.
 */
public final class CircuitBreakerKt {

    /** Stands for {@code COROUTINE_SUSPENDED}. */
    public static final Object SUSPENDED = new Object();

    private CircuitBreakerKt() {
    }

    public static final Object executeSuspendFunction(CircuitBreaker breaker, Function2 recordResult,
                                                      Function1 block, Continuation continuation) {
        StateMachine machine;
        if (breaker != null) {
            breaker.acquirePermission();
            machine = new StateMachine(breaker, continuation);
        } else {
            machine = (StateMachine) continuation;
        }
        try {
            Object result = breaker != null ? block.invoke(machine) : machine.resumed();
            if (result != SUSPENDED) {
                machine.breaker.onResult(1, TimeUnit.NANOSECONDS, result);
            }
            return result;
        } catch (CancellationException e) {
            machine.breaker.releasePermission();
            throw e;
        } catch (Throwable e) {
            machine.breaker.onError(1, TimeUnit.NANOSECONDS, e);
            throw e;
        }
    }

    /** Stands for {@code CircuitBreakerKt$executeSuspendFunction$3}. */
    private static final class StateMachine implements Continuation {

        private final CircuitBreaker breaker;
        private final Continuation completion;
        private Object result;

        StateMachine(CircuitBreaker breaker, Continuation completion) {
            this.breaker = breaker;
            this.completion = completion;
        }

        Object resumed() {
            if (result instanceof Throwable) {
                StateMachine.<RuntimeException>rethrow((Throwable) result);
            }
            return result;
        }

        @Override
        public void resumeWith(Object result) {
            this.result = result;
            Object outcome;
            try {
                outcome = executeSuspendFunction(null, null, null, this);
            } catch (Throwable t) {
                outcome = t;
            }
            completion.resumeWith(outcome);
        }

        @SuppressWarnings("unchecked")
        private static <T extends Throwable> void rethrow(Throwable t) throws T {
            throw (T) t;
        }
    }
}
