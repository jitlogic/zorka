package com.example.breakerapp;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.kotlin.circuitbreaker.CircuitBreakerKt;
import io.github.resilience4j.kotlin.circuitbreaker.FlowCircuitBreakerKt;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function1;

import java.util.concurrent.Callable;

/** A coroutine application over the fakes of resilience4j-kotlin: what suspends and where it resumes is explicit. */
public final class CoroutineScenarios {

    /** A block that returns this has suspended. */
    public static final String SUSPEND = "suspend";

    private CoroutineScenarios() {
    }

    /** A collected flow. */
    private static final class Collected {

        private final CircuitBreaker breaker;
        private final FlowCircuitBreakerKt.circuitBreaker$1 flow;

        Collected(CircuitBreaker breaker, Callable<?> body) {
            this.breaker = breaker;
            this.flow = new FlowCircuitBreakerKt.circuitBreaker$1(breaker, new Call(body));
        }
    }

    /** One call: its {@code suspend} block and its completion. */
    private static final class Call implements Function1, Continuation {

        private final Callable<?> body;
        /** What the call resumes when the block's result is there. */
        private Continuation machine;
        /** The value or the {@code Throwable} the call ended with; null while it has not. */
        private Object ended;

        Call(Callable<?> body) {
            this.body = body;
        }

        @Override
        public Object invoke(Object continuation) {
            machine = (Continuation) continuation;
            Object result = null;
            try {
                result = body.call();
            } catch (Exception e) {
                Call.<RuntimeException>rethrow(e);
            }
            return SUSPEND.equals(result) ? CircuitBreakerKt.SUSPENDED : result;
        }

        @Override
        public void resumeWith(Object result) {
            ended = result;
        }

        @SuppressWarnings("unchecked")
        private static <T extends Throwable> void rethrow(Throwable t) throws T {
            throw (T) t;
        }
    }

    /**
     * Starts a call of {@code executeSuspendFunction} on this thread. The block is the body; it suspends by returning
     * {@value #SUSPEND}.
     *
     * @return the call, to {@link #resume}
     */
    public static Object launch(Object breaker, Callable<?> body) {
        Call call = new Call(body);
        Object result = CircuitBreakerKt.executeSuspendFunction((CircuitBreaker) breaker, null, call, call);
        if (result != CircuitBreakerKt.SUSPENDED) {
            call.ended = result;
        }
        return call;
    }

    /**
     * Resumes a suspended call on this thread with the block's value, or with a {@code Throwable} as its failure.
     *
     * @return what the call ended with
     */
    public static Object resume(Object call, Object result) {
        Call c = (Call) call;
        c.machine.resumeWith(result);
        return c.ended;
    }

    /**
     * Starts to collect, on this thread, a flow guarded by {@code circuitBreaker(...)}. The upstream is the body; it
     * suspends by returning {@value #SUSPEND}, else the flow completes at once.
     *
     * @return the collected flow, to {@link #complete}
     */
    public static Object collect(Object breaker, Callable<?> body) {
        Collected collected = new Collected((CircuitBreaker) breaker, body);
        collected.flow.invokeSuspend(null);
        return collected;
    }

    /**
     * A suspended flow goes on, on this thread, to its end.
     *
     * @param failure what it fails with; null when it completes
     */
    public static void complete(Object flow, Object failure) {
        Collected c = (Collected) flow;
        new FlowCircuitBreakerKt.circuitBreaker$1$source$1(c.breaker).invokeSuspend(failure);
        c.flow.invokeSuspend(null);
    }
}
