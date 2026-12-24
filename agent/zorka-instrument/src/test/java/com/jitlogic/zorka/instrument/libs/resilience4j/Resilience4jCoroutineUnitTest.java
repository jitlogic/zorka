package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

/**
 * The calls of {@code resilience4j-kotlin}, suspend functions and flows, which suspend between the permission and the outcome: they have no
 * {@code breaker} Span, and their outcomes end none of another call. Over fakes of the Kotlin entry points.
 */
public class Resilience4jCoroutineUnitTest extends BreakerTestBase {

    private static final String COROUTINES = "com.example.breakerapp.CoroutineScenarios";

    private static final String REJECTED = "io.github.resilience4j.circuitbreaker.CallNotPermittedException";

    private final IllegalStateException failure = new IllegalStateException("application");

    private final Callable<Object> suspending = () -> "suspend";

    private Object launch(Object breaker, Callable<?> body) {
        return app.call(COROUTINES, "launch", breaker, body);
    }

    private Object resume(Object coroutine, Object result) {
        return app.call(COROUTINES, "resume", coroutine, result);
    }

    /** Runs the body on a new thread, where no call may be left open. */
    private void onThread(Callable<?> body) throws Exception {
        Throwable[] thrown = new Throwable[1];
        Thread t = new Thread(() -> {
            try {
                body.call();
                assertIdle();
            } catch (Throwable e) {
                thrown[0] = e;
            }
        });
        t.start();
        t.join(10000);
        assertFalse(t.isAlive());
        if (thrown[0] != null) {
            throw new AssertionError(thrown[0]);
        }
    }

    /**
     * No call is left open on this thread, and no Async Span is open: one that was begun and then lost ends never,
     * so it is not among {@link #breakers()}.
     */
    private void assertAllEnded() {
        assertIdle();
        assertEquals("open Async Spans", 0, ((LTracer) f.agent().getTracer()).getAsyncTable().size());
    }

    @Test
    public void theOutcomeOfACoroutineEndsNoSpanOfAnother() {
        start();
        Object breaker = call("breaker", "b", 9);
        traced(() -> {
            Object a = launch(breaker, suspending);
            Object[] b = new Object[1];
            onThread(() -> b[0] = launch(breaker, suspending));
            // B reports on the thread A asked for permission on, A on another one
            assertSame(failure, resume(b[0], failure));
            onThread(() -> {
                assertEquals("done", resume(a, "done"));
                return null;
            });
            return null;
        });

        assertEquals(describe(), 0, breakers().size());
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aSynchronousCallBesideASuspendedCoroutineHasItsOwnOutcome() throws Exception {
        start();
        Object breaker = call("breaker", "b", 9);
        TraceRecord request = traced(() -> {
            Object a = launch(breaker, suspending);
            assertThrowsSame(failure, () -> call("protect", breaker, (Callable<Object>) () -> {
                throw failure;
            }));
            onThread(() -> resume(a, "done"));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "java.lang.IllegalStateException");
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aCoroutineThatResumesInsideASynchronousCallLeavesItsSpanAlone() {
        start();
        Object breaker = call("breaker", "b", 9);
        TraceRecord request = traced(() -> {
            Object[] a = new Object[1];
            onThread(() -> a[0] = launch(breaker, suspending));
            assertThrowsSame(failure, () -> call("protect", breaker, (Callable<Object>) () -> {
                resume(a[0], "done");
                throw failure;
            }));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "java.lang.IllegalStateException");
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aCancelledCallLeavesNothingALaterOutcomeCanEnd() {
        start();
        Object breaker = call("breaker", "b", 9);
        CancellationException cancelled = new CancellationException();
        TraceRecord request = traced(() -> {
            Object a = launch(breaker, suspending);
            assertSame(cancelled, resume(a, cancelled));
            assertIdle();
            // the outcome of an asynchronous call, which has no entry of its own
            call("succeed", breaker);
            call("protect", breaker, (Callable<Object>) () -> "done");
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "success", null);
        assertCounted("b", 2, 0, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aSynchronousCallInsideTheBlockKeepsItsSpan() {
        start();
        Object breaker = call("breaker", "b", 9);
        TraceRecord request = traced(() -> {
            Object a = launch(breaker, () -> {
                assertThrowsSame(failure, () -> call("protect", breaker, (Callable<Object>) () -> {
                    throw failure;
                }));
                return "suspend";
            });
            assertEquals("done", resume(a, "done"));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "java.lang.IllegalStateException");
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void anErrorOfASynchronousCallInTheBlockLeavesItsSpanToTheCoroutine() {
        start();
        Object breaker = call("breaker", "b", 9);
        Error error = new Error("application");
        TraceRecord request = traced(() -> {
            launch(breaker, () -> {
                // the library does not catch an Error: this call has no outcome
                assertThrowsSame(error, () -> call("protect", breaker, (Callable<Object>) () -> {
                    throw error;
                }));
                return "done";
            });
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "success", null);
        assertCounted("b", 1, 0, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aCallThatDoesNotSuspendIsOnlyCounted() {
        start();
        Object breaker = call("breaker", "b", 9);
        traced(() -> {
            launch(breaker, () -> "done");
            assertThrowsSame(failure, () -> launch(breaker, () -> {
                throw failure;
            }));
            return null;
        });

        assertEquals(describe(), 0, breakers().size());
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aRefusedCallIsARejectedSpan() {
        start();
        Object breaker = call("breaker", "b", 1);
        call("transition", breaker, "open");
        TraceRecord request = traced(() -> {
            assertRejected(() -> launch(breaker, suspending));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "open", "rejected", REJECTED);
        assertCounted("b", 0, 0, 1);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void withoutTheTracerCallsAreCounted() {
        start("tracer", "no");
        Object breaker = call("breaker", "b", 9);
        Object a = launch(breaker, suspending);
        resume(a, "done");
        launch(breaker, () -> "done");

        assertCounted("b", 2, 0, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    private Object collect(Object breaker, Callable<?> body) {
        return app.call(COROUTINES, "collect", breaker, body);
    }

    private Object complete(Object flow, Object failure) {
        return app.call(COROUTINES, "complete", flow, failure);
    }

    @Test
    public void theCompletionOfAFlowEndsNoSpanOfAnother() {
        start();
        Object breaker = call("breaker", "b", 9);
        traced(() -> {
            Object a = collect(breaker, suspending);
            Object[] b = new Object[1];
            onThread(() -> b[0] = collect(breaker, suspending));
            // B reports on the thread A asked for permission on, A on another one
            complete(b[0], failure);
            onThread(() -> complete(a, null));
            return null;
        });

        assertEquals(describe(), 0, breakers().size());
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aFlowThatCompletesInsideASynchronousCallLeavesItsSpanAlone() {
        start();
        Object breaker = call("breaker", "b", 9);
        TraceRecord request = traced(() -> {
            Object[] a = new Object[1];
            onThread(() -> a[0] = collect(breaker, suspending));
            assertThrowsSame(failure, () -> call("protect", breaker, (Callable<Object>) () -> {
                complete(a[0], null);
                throw failure;
            }));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "java.lang.IllegalStateException");
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aCancelledFlowLeavesNothingALaterOutcomeCanEnd() {
        start();
        Object breaker = call("breaker", "b", 9);
        TraceRecord request = traced(() -> {
            Object a = collect(breaker, suspending);
            complete(a, new CancellationException());
            assertIdle();
            call("succeed", breaker);
            call("protect", breaker, (Callable<Object>) () -> "done");
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "success", null);
        assertCounted("b", 2, 0, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aFlowThatDoesNotSuspendIsOnlyCounted() {
        start();
        Object breaker = call("breaker", "b", 9);
        TraceRecord request = traced(() -> {
            // inside a synchronous call of the breaker, whose Span it must leave open
            return call("protect", breaker, (Callable<Object>) () -> {
                collect(breaker, () -> "done");
                assertThrowsSame(failure, () -> collect(breaker, () -> {
                    throw failure;
                }));
                return "done";
            });
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "success", null);
        assertCounted("b", 2, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aSynchronousCallInsideTheFlowKeepsItsSpan() {
        start();
        Object breaker = call("breaker", "b", 9);
        TraceRecord request = traced(() -> {
            Object a = collect(breaker, () -> {
                assertThrowsSame(failure, () -> call("protect", breaker, (Callable<Object>) () -> {
                    throw failure;
                }));
                return "suspend";
            });
            complete(a, null);
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "java.lang.IllegalStateException");
        assertCounted("b", 1, 1, 0);
        assertAllEnded();
        assertNoSpyErrors();
    }

    @Test
    public void aRefusedFlowIsARejectedSpan() {
        start();
        Object breaker = call("breaker", "b", 1);
        call("transition", breaker, "open");
        TraceRecord request = traced(() -> {
            assertRejected(() -> collect(breaker, suspending));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "open", "rejected", REJECTED);
        assertCounted("b", 0, 0, 1);
        assertAllEnded();
        assertNoSpyErrors();
    }
}
