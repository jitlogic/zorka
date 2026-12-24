package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;
import org.springframework.core.retry.RetryException;

import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Operations of Spring Framework 7's {@code RetryTemplate}. */
public class FrameworkRetryUnitTest extends RetryTestBase {

    private static final String SYSTEM = "spring.framework";
    private static final String GET_NAME = "com.example.RetryTarget.call";
    private static final String NAME = "RetryTarget.call";

    private final IllegalStateException failure = new IllegalStateException("application");

    private Callable<Object> framework(String name, int failures) {
        return () -> call("framework", name, failures, failure);
    }

    /** The body, which ends exhausted: {@code RetryException} with the application's failure. */
    private Callable<Object> exhausted(Callable<Object> body) {
        return () -> {
            try {
                body.call();
                fail("no exception");
            } catch (IllegalStateException e) {
                // the test loader wraps the checked exception
                assertEquals(RetryException.class.getName(), e.getCause().getClass().getName());
                assertSame(failure, e.getCause().getCause());
            }
            return null;
        };
    }

    private void assertStackEmpty() {
        assertTrue(f.module(SpringResilienceModule.class).idle());
    }

    @Test
    public void aSuccessTheFirstTimeIsOneAttempt() {
        start();
        TraceRecord span = traced(() -> {
            assertEquals("done", call("framework", GET_NAME, 0, failure));
            return null;
        });

        assertRetry(span, SYSTEM, NAME, 1, "success");
        assertCounted(SYSTEM, NAME, "success", 1, 1);
        assertStackEmpty();
        assertNoSpyErrors();
    }

    @Test
    public void twoRetriesThenSuccessAreThreeAttempts() {
        start();
        assertRetry(traced(framework(GET_NAME, 2)), SYSTEM, NAME, 3, "success");
        assertCounted(SYSTEM, NAME, "success", 1, 3);
        assertStackEmpty();
        assertNoSpyErrors();
    }

    @Test
    public void exhaustionIsExhausted() {
        start();
        assertRetry(traced(exhausted(framework(GET_NAME, 3))), SYSTEM, NAME, 3, "exhausted");
        assertCounted(SYSTEM, NAME, "exhausted", 1, 3);
        assertStackEmpty();
        assertNoSpyErrors();
    }

    @Test
    public void anOperationWithoutANameIsUnnamed() {
        start();
        assertRetry(traced(framework(null, 0)), SYSTEM, "unnamed", 1, "success");
        assertRetry(traced(framework("", 0)), SYSTEM, "unnamed", 1, "success");
        assertCounted(SYSTEM, "unnamed", "success", 2, 2);
        assertNoSpyErrors();
    }

    @Test
    public void aLambdaIsNamedAfterItsClassWithoutTheNumberPastTheSlash() {
        start();
        TraceRecord span = traced(() -> call("lambda", 1, failure));

        String name = String.valueOf(attr(span, "retry.name"));
        assertTrue(name, name.startsWith("RetryScenarios$$Lambda") && !name.contains("/"));
        assertRetry(span, SYSTEM, name, 2, "success");
        assertNoSpyErrors();
    }

    @Test
    public void aNestedOperationIsRecordedAndTheOuterOneStaysOnTheSpan() {
        start();
        assertRetry(traced(() -> call("nested", "outer", 1, "inner", 2, failure)), SYSTEM, "outer", 2, "success");
        // the inner operation ran in each of the outer one's two attempts
        assertCounted(SYSTEM, "inner", "success", 2, 6);
        assertCounted(SYSTEM, "outer", "success", 1, 2);
        assertStackEmpty();
        assertNoSpyErrors();
    }

    @Test
    public void sixteenNestedOperationsAreRecordedAndDeeperOnesAreNot() {
        start();
        assertRetry(traced(() -> call("deep", 17, 2, failure)), SYSTEM, "L1", 1, "success");

        assertCounted(SYSTEM, "L1", "success", 1, 1);
        assertCounted(SYSTEM, "L15", "success", 1, 1);
        // the retry of the 17th level is nobody's
        assertCounted(SYSTEM, "L16", "success", 1, 2);
        assertEquals(0, scrape.value(CALLS, "retry_name=\"L17\""), 0);
        assertStackEmpty();
        assertNoSpyErrors();
    }

    @Test
    public void withoutASpanOnlyTheMetricsAreFed() {
        start();
        call("framework", GET_NAME, 1, failure);

        assertEquals(describe(), 0, out.size());
        assertCounted(SYSTEM, NAME, "success", 1, 2);
        assertStackEmpty();
        assertNoSpyErrors();
    }
}
