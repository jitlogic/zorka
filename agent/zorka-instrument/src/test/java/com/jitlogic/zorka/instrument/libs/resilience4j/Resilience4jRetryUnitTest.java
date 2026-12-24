package com.jitlogic.zorka.instrument.libs.resilience4j;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** The attempts and the outcome of an operation retried by a Resilience4j Retry. */
public class Resilience4jRetryUnitTest extends BreakerTestBase {

    private final IllegalStateException failure = new IllegalStateException("application");

    private Object retry(String name, boolean failAfterMaxAttempts) {
        return call("retry", name, failAfterMaxAttempts, (Runnable) () -> { });
    }

    /** Fails so many times, then answers {@code "done"}. */
    private Callable<Object> body(int failures) {
        int[] attempts = new int[1];
        return () -> {
            if (attempts[0]++ < failures) {
                throw failure;
            }
            return "done";
        };
    }

    private void assertRetry(TraceRecord request, String name, int attempts, String outcome) {
        assertEquals(describe(), "resilience4j " + name + " " + attempts + " " + outcome,
            attr(request, "retry.system") + " " + attr(request, "retry.name") + " "
                + attr(request, "retry.attempts") + " " + attr(request, "retry.outcome"));
        // one operation, whatever its context was told
        String op = "retry_name=\"" + name + "\"";
        assertEquals(1, GaugeScrape.containing(
            GaugeScrape.containing(scrape.collected(), "retry_calls_total{"), op).size());
        assertEquals(1, scrape.value("retry_calls_total", "retry_system=\"resilience4j\"", op,
            "retry_outcome=\"" + outcome + "\""), 0);
        assertEquals(attempts, scrape.value("retry_attempts_total", "retry_system=\"resilience4j\"", op), 0);
        assertNoSpyErrors();
    }

    @Test
    public void anOperationThatSucceedsAtOnceHasOneAttempt() {
        start();
        Object retry = retry("r", false);
        assertRetry(traced(() -> call("retried", retry, body(0))), "r", 1, "success");
    }

    @Test
    public void theLastAttemptMaySucceed() {
        start();
        Object retry = retry("r", false);
        assertRetry(traced(() -> call("retried", retry, body(2))), "r", 3, "success");
    }

    @Test
    public void threeFailuresExhaustTheOperation() {
        start();
        Object retry = retry("r", false);
        assertRetry(traced(() -> {
            assertThrowsSame(failure, () -> call("retried", retry, body(3)));
            return null;
        }), "r", 3, "exhausted");
    }

    @Test
    public void theDecoratorsOfSuppliersAreRecordedToo() {
        start();
        Object retry = retry("r", false);
        assertRetry(traced(() -> {
            assertThrowsSame(failure, () -> call("retriedSupplier", retry, failure));
            return null;
        }), "r", 3, "exhausted");
    }

    @Test
    public void anExceptionThatIsNotRetriedEndsTheFirstAttempt() {
        start();
        Object retry = retry("r", false);
        IllegalArgumentException fatal = new IllegalArgumentException("application");
        assertRetry(traced(() -> {
            assertThrowsSame(fatal, () -> call("retried", retry, (Callable<Object>) () -> {
                throw fatal;
            }));
            return null;
        }), "r", 1, "exhausted");
    }

    @Test
    public void resultsThatAreRetriedToTheEndExhaustTheOperation() {
        start();
        Object retry = retry("r", false);
        assertRetry(traced(() -> call("retried", retry, (Callable<Object>) () -> "again")), "r", 3, "exhausted");
    }

    @Test
    public void anExhaustedOperationIsCountedOnceWhenTheContextIsToldItsOwnException() {
        start();
        Object retry = retry("r", true);
        assertRetry(traced(() -> {
            try {
                call("retried", retry, (Callable<Object>) () -> "again");
                fail("no exception");
            } catch (IllegalStateException e) {
                assertEquals("Retry 'r' has exhausted all attempts", e.getMessage());
            }
            return null;
        }), "r", 3, "exhausted");
    }

    @Test
    public void aSuccessThatAnEventConsumerBreaksIsNotTheEndOfTheOperation() {
        start();
        int[] events = new int[1];
        Object retry = call("retry", "r", false, (Runnable) () -> {
            events[0]++;
            throw failure;
        });
        // fails, succeeds (the consumer throws: a second failure), succeeds (the consumer again: a third one)
        assertRetry(traced(() -> {
            assertThrowsSame(failure, () -> call("retried", retry, body(1)));
            return null;
        }), "r", 3, "exhausted");
        assertEquals(2, events[0]);
    }

    @Test
    public void attributesStayOnTheRequestWhenTheRetriedCallGoesThroughABreaker() {
        start();
        Object breaker = call("breaker", "b", 9);
        Object retry = retry("r", false);
        Callable<Object> body = body(1);
        TraceRecord request = traced(() ->
            call("retried", retry, (Callable<Object>) () -> call("protect", breaker, body)));

        assertRetry(request, "r", 2, "success");
        assertEquals(describe(), 2, breakers().size());
        for (TraceRecord span : breakers()) {
            SpanContexts.assertChild(request, span);
            assertEquals(null, attr(span, "retry.system"));
        }
        assertCounted("b", 1, 1, 0);
        assertIdle();
    }
}
