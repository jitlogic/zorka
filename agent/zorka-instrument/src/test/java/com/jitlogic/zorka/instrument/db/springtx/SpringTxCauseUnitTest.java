package com.jitlogic.zorka.instrument.db.springtx;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class SpringTxCauseUnitTest extends SpringTxTestBase {

    private final IllegalStateException outer = new IllegalStateException("outer");
    private final IllegalArgumentException inner = new IllegalArgumentException("inner");

    private static final String OUTER = "java.lang.IllegalStateException";
    private static final String INNER = "java.lang.IllegalArgumentException";

    private String slot() {
        return f.module(SpringTxModule.class).currentCause();
    }

    private Runnable rollingBack() {
        return () -> call("rollback", "datasource", null);
    }

    private void intercept(int arguments, Throwable thrown, Runnable completion) {
        call("intercept", arguments, thrown, completion);
    }

    /** Runs the call, expecting it to throw exactly this; leaves no cause behind. */
    private void assertThrowsSame(RuntimeException expected, Runnable call) {
        try {
            call.run();
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(expected, e);
        }
        assertNull(slot());
    }

    private TraceRecord inSpan(Runnable body) {
        return traced(() -> {
            body.run();
            assertNull(slot());
            return null;
        });
    }

    @Test
    public void theInterceptorsOfBothLinesTellTheCause() {
        start();
        for (int arguments : new int[]{2, 3}) {
            assertTransaction(inSpan(() -> intercept(arguments, outer, rollingBack())), "rollback", OUTER);
        }
        assertNoSpyErrors();
    }

    @Test
    public void theTemplateTellsTheCause() {
        start();
        assertTransaction(inSpan(() -> assertThrowsSame(outer, () -> call("template", outer))), "rollback", OUTER);
        assertNoSpyErrors();
    }

    @Test
    public void aRollbackAfterAFailedCommitHasTheCommitsFailure() {
        start();
        assertTransaction(inSpan(() -> assertThrowsSame(outer, () -> call("commit", "jdbc", outer, true))),
            "rollback", OUTER);
        assertNoSpyErrors();
    }

    @Test
    public void anInnerProviderWinsAndThenTheOuterCauseIsBack() {
        start();
        Runnable nested = () -> assertThrowsInner(() -> call("template", inner));

        // the outer completion rolls back last: its own cause again
        assertTransaction(inSpan(() -> intercept(2, outer, () -> {
            assertEquals(OUTER, slot());
            nested.run();
            assertEquals(OUTER, slot());
            rollingBack().run();
        })), "rollback", OUTER);

        // the inner one rolls back last
        assertTransaction(inSpan(() -> intercept(3, outer, () -> {
            rollingBack().run();
            nested.run();
        })), "rollback", INNER);
        assertNoSpyErrors();
    }

    private void assertThrowsInner(Runnable call) {
        try {
            call.run();
            fail("no exception");
        } catch (IllegalArgumentException e) {
            assertSame(inner, e);
        }
    }

    @Test
    public void aRollbackWithoutAProviderHasNoCauseAlsoAfterOneThatHadOne() {
        start();
        assertTransaction(inSpan(() -> assertThrowsSame(outer, () -> call("template", outer))), "rollback", OUTER);
        assertTransaction(inSpan(rollingBack()), "rollback", null);
        assertNoSpyErrors();
    }

    @Test
    public void aProviderThatThrowsLeavesNoCause() {
        start();
        for (int arguments : new int[]{2, 3}) {
            assertThrowsSame(inner, () -> intercept(arguments, outer, () -> {
                throw inner;
            }));
        }
        // rollbackOnException and doRollbackOnCommitException throw when the rollback itself fails
        assertTransaction(inSpan(() -> assertThrowsSame(inner, () -> call("template", outer, inner))),
            "rollback", OUTER);
        assertTransaction(inSpan(() -> assertThrowsSame(inner, () -> call("commit", "datasource", outer, true, inner))),
            "rollback", OUTER);
        assertNoSpyErrors();
    }

    @Test
    public void withoutTracingNoCauseProbeIsRegistered() {
        startWithoutTracing();
        assertEquals(Arrays.asList("SPRING_TX_COMMIT", "SPRING_TX_ROLLBACK"), probes());
    }
}
