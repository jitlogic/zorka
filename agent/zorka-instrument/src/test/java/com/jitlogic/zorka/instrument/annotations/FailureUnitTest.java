package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.io.EOFException;
import java.io.IOException;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@code @Failure} on Spans: which are marked, and with what {@code error.type}. */
public class FailureUnitTest extends AnnotationsTestBase {

    /** Calls the method in an {@code outer} Span; an exception must be the very one it is given. */
    private void run(String method, Object... args) {
        try {
            traced("Failures", method, args);
            assertFalse("not thrown: " + args[0], args[0] instanceof Exception);
        } catch (RuntimeException e) {
            Throwable t = e == args[0] ? e : e.getCause();
            while (t instanceof IllegalStateException && t != args[0]) {
                t = t.getCause();
            }
            assertSame(args[0], t);
        }
    }

    private void assertSpan(int index, boolean error, Object errorType) {
        TraceRecord span = spans("app").get(index);
        assertEquals("error", error, error(span));
        assertEquals(errorType, attrs(span).get("error.type"));
    }

    @Test
    public void firstMatchingConditionGivesTheType() {
        start();
        run("typed", "OK");
        run("typed", "REJECTED");
        run("typed", "LATE");
        run("typed", "OTHER");
        assertSpan(0, false, null);
        assertSpan(1, true, "rejected");
        assertSpan(2, true, "late LATE");
        assertSpan(3, true, "_OTHER");
        for (TraceRecord outer : spans("outer")) {
            assertFalse("the surrounding Span is judged on its own", error(outer));
            assertEquals(map(), attrs(outer));
        }
    }

    @Test
    public void ignoredExceptionsLeaveTheSpanUnmarked() {
        start();
        run("ignoring", new IOException("named"));
        run("ignoring", new EOFException("a subclass"));
        run("ignoring", new IllegalStateException("the second class"));
        run("ignoring", new IllegalArgumentException("another"));
        assertSpan(0, false, null);
        assertSpan(1, false, null);
        assertSpan(2, false, null);
        assertSpan(3, true, null);
        assertTrue("the exception is still shown", spans("app").get(0).getException() != null);
        assertTrue("it also left the surrounding Span", error(spans("outer").get(0)));
    }

    @Test
    public void nothingIsMarkedWithoutASpanOfTheMethod() {
        start();
        run("sometimes", "REJECTED", false);
        run("untraced", "REJECTED");
        assertEquals(0, spans("app").size());
        assertEquals(2, spans("outer").size());
        for (TraceRecord outer : spans("outer")) {
            assertFalse(error(outer));
            assertEquals(map(), attrs(outer));
        }
        run("sometimes", "REJECTED", true);
        assertSpan(0, true, "rejected");
    }

    @Test
    public void failedShortCallIsDroppedLikeAnyOther() {
        start();
        call("Failures", "shortCall", "x");
        assertEquals(0, spans("app").size());
    }

    @Test
    public void conditionAndTypeOfParametersAreReadAtEntry() {
        start();
        run("changed", new StringBuilder());
        assertSpan(0, true, "0");
    }

    @Test
    public void spanOfAnotherModuleIsMarkedOnlyWhenTraceApplies() {
        start();
        beginJobAt("Failures", "job");
        beginJobAt("Failures", "tracedJob");
        run("job", "REJECTED");
        run("tracedJob", "REJECTED");
        run("tracedJob", new IOException("ignored, but the Span is not this Module's"));
        assertFalse(error(spans("job").get(0)));
        assertTrue(error(spans("job").get(1)));
        assertEquals("rejected", attrs(spans("job").get(1)).get("error.type"));
        assertTrue(error(spans("job").get(2)));
        assertEquals(Collections.emptyList(), problems());
    }
}
