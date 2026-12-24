package com.jitlogic.zorka.instrument.db.springtx;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.Collections;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SpringTxCompletionUnitTest extends SpringTxTestBase {

    private static final String[] MANAGERS = {"datasource", "jdbc"};

    private final IllegalStateException failure = new IllegalStateException("application");

    private static final String FAILED = "error_type=\"java.lang.IllegalStateException\"";

    private Callable<Object> commit(String kind, RuntimeException e, boolean thenRollback) {
        return () -> call("commit", kind, e, thenRollback);
    }

    private Callable<Object> rollback(String kind, RuntimeException e) {
        return () -> call("rollback", kind, e);
    }

    /** The body with its expected failure caught inside the Span. */
    private Callable<Object> failing(Callable<Object> body) {
        return () -> {
            try {
                body.call();
                fail("no exception");
            } catch (IllegalStateException e) {
                assertSame(failure, e);
            }
            return null;
        };
    }

    @Test
    public void aCommitIsOneRecordAndTheSpansOutcome() {
        start();
        for (String kind : MANAGERS) {
            TraceRecord span = traced(commit(kind, null, false));
            assertTrue("doCommit is a Method Call of the Span", span.numChildren() > 0);
            assertTransaction(span, "commit", null);
        }
        assertEquals(2, value(COUNT, COMMITS), 0);
        assertEquals(0, value(COUNT, ROLLBACKS), 0);
        assertEquals(2L, ((Number) f.zabbix("spring.tx.completion.calls[commit]")).longValue());
        assertNoSpyErrors();
    }

    @Test
    public void aRollbackIsOneRecordAlsoThroughASubclassChain() {
        start();
        for (String kind : MANAGERS) {
            assertTransaction(traced(rollback(kind, null)), "rollback", null);
        }
        assertTransaction(traced(() -> call("commitRollbackOnly", "datasource")), "rollback", null);

        assertEquals(3, value(COUNT, ROLLBACKS), 0);
        assertEquals(0, value(COUNT, COMMITS), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aFailedCommitRecordsItsErrorTypeAndNoOutcomeOnTheSpan() {
        start();
        assertTransaction(traced(failing(commit("jdbc", failure, false))), null, null);
        assertEquals(1, value(COUNT, COMMITS, FAILED), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aCommitThatFailsAndRollsBackIsBoth() {
        start();
        assertEquals("rollback", attr(traced(failing(commit("datasource", failure, true))), OUTCOME));
        assertEquals(1, value(COUNT, COMMITS, FAILED), 0);
        assertEquals(1, value(COUNT, ROLLBACKS), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aFailedRollbackIsARollbackWithItsErrorType() {
        start();
        assertTransaction(traced(failing(rollback("jdbc", failure))), "rollback", null);
        assertEquals(1, value(COUNT, ROLLBACKS, FAILED), 0);
        assertEquals(1, value(COUNT, ROLLBACKS), 0);
        assertNoSpyErrors();
    }

    @Test
    public void theLastCompletionOfASpanWins() {
        start();
        TraceRecord span = traced(() -> {
            call("rollback", "datasource", null);
            return call("commit", "datasource", null, false);
        });
        assertTransaction(span, "commit", null);
    }

    @Test
    public void outsideASpanOnlyTheMetricIsWritten() {
        start();
        out.clear();
        call("commit", "datasource", null, false);
        call("rollback", "jdbc", null);

        assertEquals(describe(), 0, out.size());
        assertEquals(1, value(COUNT, COMMITS), 0);
        assertEquals(1, value(COUNT, ROLLBACKS), 0);
        assertNoSpyErrors();
    }

    @Test
    public void completionsAreTimedWithTheTracerOff() {
        startWithoutTracing();
        call("commit", "datasource", null, false);
        call("rollback", "jdbc", null);

        assertEquals(1, value(COUNT, COMMITS), 0);
        assertEquals(1, value(COUNT, ROLLBACKS), 0);
        assertEquals(java.util.Arrays.asList("SPRING_TX_COMMIT", "SPRING_TX_ROLLBACK"), probes());
        assertNoSpyErrors();
    }

    @Test
    public void withTheGroupOffThereIsNoProbeAndNoSeries() {
        start("spring.tx.instrument", "no");
        call("commit", "datasource", null, false);
        call("rollback", "jdbc", null);

        assertEquals(Collections.emptyList(), probes());
        assertEquals(0, GaugeScrape.containing(collected(), "spring_tx").size());
    }
}
