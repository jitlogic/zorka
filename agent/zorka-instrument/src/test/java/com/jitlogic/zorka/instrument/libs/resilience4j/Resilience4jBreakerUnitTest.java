package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** The {@code breaker} Span and {@code breaker.calls} of a call protected by a Resilience4j CircuitBreaker. */
public class Resilience4jBreakerUnitTest extends BreakerTestBase {

    private static final String REJECTED = "io.github.resilience4j.circuitbreaker.CallNotPermittedException";

    private final IllegalStateException failure = new IllegalStateException("application");

    private final Callable<Object> failing = () -> {
        throw failure;
    };

    @Test
    public void aPermittedCallIsASpanOfTheRequest() {
        start();
        Object breaker = call("breaker", "b", 2);
        TraceRecord request = traced(() -> {
            assertEquals("done", call("protect", breaker, (Callable<Object>) () -> "done"));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "success", null);
        assertCounted("b", 1, 0, 0);
        assertIdle();
        assertNoSpyErrors();
    }

    @Test
    public void aFailedCallHasTheExceptionOfTheApplication() {
        start();
        Object breaker = call("breaker", "b", 2);
        TraceRecord request = traced(() -> {
            assertThrowsSame(failure, () -> call("protect", breaker, failing));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "java.lang.IllegalStateException");
        assertCounted("b", 0, 1, 0);
        assertIdle();
        assertNoSpyErrors();
    }

    @Test
    public void aRefusedCallIsARejectedSpan() {
        start();
        Object breaker = call("breaker", "b", 1);
        call("transition", breaker, "open");
        TraceRecord request = traced(() -> {
            assertRejected(() -> call("protect", breaker, failing));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "open", "rejected", REJECTED);
        assertCounted("b", 0, 0, 1);
        assertIdle();
        assertNoSpyErrors();
    }

    @Test
    public void aRefusedTryIsOnlyCounted() {
        start();
        Object breaker = call("breaker", "b", 1);
        traced(() -> {
            assertEquals(true, call("tryAcquire", breaker));
            call("transition", breaker, "forced_open");
            assertEquals(false, call("tryAcquire", breaker));
            return null;
        });

        assertEquals(describe(), 0, breakers().size());
        assertCounted("b", 0, 0, 1);
        assertIdle();
    }

    @Test
    public void aResultRecordedAsFailureIsAnError() {
        start();
        Object breaker = call("breaker", "b", 2);
        TraceRecord request = traced(() -> {
            assertEquals("failure", call("protect", breaker, (Callable<Object>) () -> "failure"));
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "_OTHER");
        assertCounted("b", 0, 1, 0);
        assertIdle();
        assertNoSpyErrors();
    }

    @Test
    public void aPredicateThatThrowsLeavesTheOutcomeToTheErrorThatFollows() {
        start();
        Object breaker = call("breaker", "b", 2);
        TraceRecord request = traced(() -> {
            try {
                call("protect", breaker, (Callable<Object>) () -> "broken");
            } catch (IllegalStateException e) {
                assertEquals("predicate", e.getMessage());
            }
            return null;
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "error", "java.lang.IllegalStateException");
        assertCounted("b", 0, 1, 0);
        assertIdle();
    }

    @Test
    public void nestedCallsEndTheirOwnSpans() {
        start();
        Object outer = call("breaker", "outer", 2);
        Object inner = call("breaker", "inner", 2);
        TraceRecord request = traced(() -> {
            assertThrowsSame(failure, () -> call("protect", outer, (Callable<Object>) () -> {
                call("protect", inner, (Callable<Object>) () -> "done");
                throw failure;
            }));
            return null;
        });

        List<TraceRecord> spans = breakers();
        assertEquals(describe(), 2, spans.size());
        TraceRecord first = "inner".equals(attr(spans.get(0), "breaker.name")) ? spans.get(0) : spans.get(1);
        TraceRecord second = first == spans.get(0) ? spans.get(1) : spans.get(0);
        assertBreaker(first, "inner", "closed", "success", null);
        assertBreaker(second, "outer", "closed", "error", "java.lang.IllegalStateException");
        // an Async Span is never current: both are children of the request
        SpanContexts.assertChild(request, first);
        SpanContexts.assertChild(request, second);
        assertCounted("inner", 1, 0, 0);
        assertCounted("outer", 0, 1, 0);
        assertIdle();
    }

    @Test
    public void anOutcomeOnAnotherThreadIsOnlyCounted() throws Exception {
        start();
        Object breaker = call("breaker", "b", 9);
        traced(() -> {
            assertEquals(true, call("tryAcquire", breaker));
            Thread t = new Thread(() -> {
                call("succeed", breaker);
                call("fail", breaker, failure);
                call("result", breaker, "failure");
                call("result", breaker, "done");
            });
            t.start();
            t.join(10000);
            return null;
        });

        assertEquals(describe(), 0, breakers().size());
        assertCounted("b", 2, 2, 0);
        assertIdle();
        assertNoSpyErrors();
    }

    @Test
    public void ofNineOpenCallsTheOldestLosesItsSpan() {
        start();
        Object breaker = call("breaker", "b", 2);
        traced(() -> {
            for (int i = 0; i < 9; i++) {
                call("acquire", breaker);
            }
            for (int i = 0; i < 9; i++) {
                call("succeed", breaker);
            }
            return null;
        });

        assertEquals(describe(), 8, breakers().size());
        assertCounted("b", 9, 0, 0);
        assertIdle();
    }

    @Test
    public void aCallThatThrowsAnErrorHasNoOutcomeAndLeavesTheNextCallRight() {
        start();
        Object breaker = call("breaker", "b", 2);
        StackOverflowError error = new StackOverflowError();
        TraceRecord request = traced(() -> {
            assertThrowsSame(error, () -> call("protect", breaker, (Callable<Object>) () -> {
                throw error;
            }));
            return call("protect", breaker, (Callable<Object>) () -> "done");
        });

        assertBreaker(onlyBreaker(request), "b", "closed", "success", null);
        assertCounted("b", 1, 0, 0);
        assertFalse(f.module(Resilience4jModule.class).idle());
    }

    @Test
    public void withoutTheTracerCallsAreCounted() {
        start("tracer", "no");
        Object breaker = call("breaker", "b", 1);
        call("protect", breaker, (Callable<Object>) () -> "done");
        assertThrowsSame(failure, () -> call("protect", breaker, failing));
        assertRejected(() -> call("protect", breaker, failing));

        assertCounted("b", 1, 1, 1);
        assertIdle();
        assertNoSpyErrors();
    }

    @Test
    public void aBreakerWithoutANameIsNotRecorded() {
        start();
        Object breaker = call("breaker", "", 2);
        traced(() -> call("protect", breaker, (Callable<Object>) () -> "done"));

        assertEquals(describe(), 0, breakers().size());
        assertEquals("[]", GaugeScrape.containing(scrape.collected(), "breaker_").toString());
        assertIdle();
    }
}
