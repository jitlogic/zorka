package com.jitlogic.zorka.instrument;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** {@link RootCause}: the {@code error.type} of a wrapped exception. */
public class RootCauseUnitTest {

    @Test
    public void theDeepestCauseOfAChain() {
        Throwable e = new IllegalStateException(new IllegalArgumentException(new ArithmeticException()));

        assertEquals("java.lang.ArithmeticException", RootCause.typeOf(e));
    }

    @Test
    public void anExceptionWithoutACauseIsItsOwnRoot() {
        assertEquals("java.lang.IllegalStateException", RootCause.typeOf(new IllegalStateException()));
    }

    @Test(timeout = 10000)
    public void aCycleOfCausesEnds() {
        Throwable a = new IllegalStateException();
        a.initCause(new IllegalStateException(a));

        assertEquals("java.lang.IllegalStateException", RootCause.typeOf(a));
    }

    @Test
    public void aCauseThatCannotBeReadEndsTheWalk() {
        Throwable broken = new ArithmeticException() {
            @Override
            public synchronized Throwable getCause() {
                throw new UnsupportedOperationException();
            }
        };

        assertEquals(broken.getClass().getName(), RootCause.typeOf(new IllegalStateException(broken)));
    }

    @Test
    public void whatIsNoThrowableHasNoType() {
        assertNull(RootCause.typeOf(null));
        assertNull(RootCause.typeOf("java.lang.ArithmeticException"));
    }
}
