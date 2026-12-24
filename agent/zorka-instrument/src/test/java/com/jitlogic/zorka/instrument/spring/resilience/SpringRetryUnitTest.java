package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.lang.reflect.UndeclaredThrowableException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** spring-retry operations, on the shapes of 2.0.4 and 2.0.13. */
@RunWith(Parameterized.class)
public class SpringRetryUnitTest extends RetryTestBase {

    private static final String SYSTEM = "spring.retry";
    private static final String NAME = "annotated";

    @Parameterized.Parameters(name = "current={0}")
    public static List<Object[]> shapes() {
        return Arrays.asList(new Object[][]{{false}, {true}});
    }

    private final boolean current;
    private final IllegalStateException failure = new IllegalStateException("application");

    public SpringRetryUnitTest(boolean current) {
        this.current = current;
    }

    /** The body, which fails with {@code expected}. */
    private Callable<Object> failing(RuntimeException expected, Callable<Object> body) {
        return () -> {
            try {
                body.call();
                fail("no exception");
            } catch (RuntimeException e) {
                assertSame(expected, e);
            }
            return null;
        };
    }

    private Callable<Object> retry(String name, int failures) {
        return () -> call("retry", current, name, failures, failure);
    }

    @Test
    public void aSuccessAfterTwoFailuresIsThreeAttempts() {
        start();
        TraceRecord span = traced(() -> {
            assertEquals("done", call("retry", current, NAME, 2, failure));
            return null;
        });

        assertRetry(span, SYSTEM, NAME, 3, "success");
        assertCounted(SYSTEM, NAME, "success", 1, 3);
        assertEquals(1L, ((Number) f.zabbix("retry.calls.count[spring.retry,annotated,success]")).longValue());
        assertEquals(3L, ((Number) f.zabbix("retry.attempts.count[spring.retry,annotated]")).longValue());
        assertNoSpyErrors();
    }

    @Test
    public void anAlwaysFailingOperationIsExhausted() {
        start();
        assertRetry(traced(failing(failure, retry(NAME, 3))), SYSTEM, NAME, 3, "exhausted");
        assertCounted(SYSTEM, NAME, "exhausted", 1, 3);
        assertNoSpyErrors();
    }

    @Test
    public void aRecoveredOperationIsRecovered() {
        start();
        TraceRecord span = traced(() -> {
            assertEquals("recovered", call("recover", current, NAME, failure));
            return null;
        });

        assertRetry(span, SYSTEM, NAME, 3, "recovered");
        assertCounted(SYSTEM, NAME, "recovered", 1, 3);
        assertNoSpyErrors();
    }

    /** 2.0.13 unwraps an {@code UndeclaredThrowableException} of the recoverer, 2.0.4 lets it through. */
    @Test
    public void aFailingRecoveryIsExhausted() {
        start();
        IllegalStateException recovery = new IllegalStateException("recovery");
        TraceRecord plain = traced(failing(recovery,
            () -> call("recoverFailing", current, NAME, failure, recovery)));
        UndeclaredThrowableException wrapper = new UndeclaredThrowableException(recovery);
        TraceRecord wrapped = traced(failing(current ? recovery : wrapper,
            () -> call("recoverFailing", current, NAME, failure, wrapper)));

        assertRetry(plain, SYSTEM, NAME, 3, "exhausted");
        assertRetry(wrapped, SYSTEM, NAME, 3, "exhausted");
        assertCounted(SYSTEM, NAME, "exhausted", 2, 6);
        assertNoSpyErrors();
    }

    @Test
    public void anOperationWithoutAContextNameIsUnnamed() {
        start();
        assertRetry(traced(retry(null, 0)), SYSTEM, "unnamed", 1, "success");
        assertCounted(SYSTEM, "unnamed", "success", 1, 1);
        assertNoSpyErrors();
    }

    @Test
    public void statefulRetryIsNotRecorded() {
        start();
        assertNoRetry(traced(() -> call("stateful", current, NAME, 0, failure)));
        assertNoRetry(traced(failing(failure, () -> call("stateful", current, NAME, 1, failure))));
        assertNothingCounted();
        assertNoSpyErrors();
    }

    @Test
    public void anInterruptedBackOffIsExhausted() {
        start();
        IllegalStateException interrupt = new IllegalStateException("interrupted");
        TraceRecord span = traced(failing(interrupt, () -> call("interrupted", current, NAME, failure, interrupt)));

        assertRetry(span, SYSTEM, NAME, 1, "exhausted");
        assertCounted(SYSTEM, NAME, "exhausted", 1, 1);
        assertNoSpyErrors();
    }

    @Test
    public void withoutASpanOnlyTheMetricsAreFed() throws Exception {
        start();
        call("retry", current, NAME, 1, failure);
        call("retry", current, NAME, 2, failure);

        assertEquals(describe(), 0, out.size());
        assertCounted(SYSTEM, NAME, "success", 2, 5);
        assertNoSpyErrors();
    }

    @Test
    public void aRecordWithAMissingOrInvalidFieldRecordsNothing() {
        start();
        SpyLib spy = f.agent().getSpyLib();
        RetryRecorder recorder = f.module(SpringResilienceModule.class).recorder;
        spy.add(spy.instance("RECORD")
            .onReturn(spy.fetchArg(RetryRecorder.F_SYSTEM, 0), spy.fetchArg(RetryRecorder.F_NAME, 1),
                spy.fetchArg(RetryRecorder.F_ATTEMPTS, 2), spy.fetchArg(RetryRecorder.F_OUTCOME, 3),
                recorder.record())
            .include(spy.byMethod(APP, "record")));

        Object[][] invalid = {
            {null, NAME, 1, "success"}, {"", NAME, 1, "success"}, {7, NAME, 1, "success"},
            {SYSTEM, null, 1, "success"}, {SYSTEM, "", 1, "success"}, {SYSTEM, 7, 1, "success"},
            {SYSTEM, NAME, null, "success"}, {SYSTEM, NAME, 0, "success"}, {SYSTEM, NAME, 1L, "success"},
            {SYSTEM, NAME, 1, null}, {SYSTEM, NAME, 1, "failed"}
        };
        for (Object[] fields : invalid) {
            assertNoRetry(traced(() -> call("record", fields)));
        }
        assertNothingCounted();

        assertRetry(traced(() -> call("record", "resilience4j", NAME, 1, "success")), "resilience4j", NAME, 1,
            "success");
        assertNoSpyErrors();
    }
}
