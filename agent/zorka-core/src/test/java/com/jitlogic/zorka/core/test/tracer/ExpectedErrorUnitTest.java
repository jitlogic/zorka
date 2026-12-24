package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** {@code traceErrorExpected()} with the local tracer: which Spans go out with {@code ERROR_MARK}. */
public class ExpectedErrorUnitTest extends ZorkaFixture {

    private static final long MS = 1000000L;

    private static final int OUTER = 41, INNER = 42, CALL = 43;

    private final List<TraceRecord> out = new ArrayList<TraceRecord>();
    private final Exception error = new IllegalStateException("expected");
    private LTraceHandler th;

    public ExpectedErrorUnitTest() {
        configProperties.setProperty("tracer", "yes");
    }

    @Before
    public void setUp() {
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        });
        th = ((LTracer) agentInstance.getTracer()).getLtHandler();
    }

    private void enterSpan(int mid, String type, long tstamp) {
        th.traceEnter(mid, tstamp);
        tracer.traceBegin(type, 0);
    }

    private static boolean errorMark(TraceRecord span) {
        return span.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    @Test
    public void spanWithAnExpectedExceptionHasNoErrorMarkButKeepsTheException() {
        enterSpan(OUTER, "APP", 10 * MS);
        tracer.traceErrorExpected();
        th.traceError(error, 20 * MS);

        assertEquals(1, out.size());
        assertFalse(errorMark(out.get(0)));
        assertTrue("sent", out.get(0).getMarker().hasFlag(TraceMarker.SENT_MARK));
        assertTrue("exception kept", out.get(0).getException() instanceof SymbolicException);
    }

    @Test
    public void spanWithoutTheCallHasTheErrorMark() {
        enterSpan(OUTER, "APP", 10 * MS);
        th.traceError(error, 20 * MS);

        assertTrue(errorMark(out.get(0)));
    }

    @Test
    public void exceptionThatPassedThroughFromAMethodCallIsExpectedToo() {
        enterSpan(OUTER, "APP", 10 * MS);
        th.traceEnter(CALL, 11 * MS);
        th.traceError(error, 19 * MS);
        tracer.traceErrorExpected();
        th.traceError(error, 20 * MS);

        assertEquals(1, out.size());
        assertTrue(out.get(0).hasFlag(TraceRecord.EXCEPTION_PASS));
        assertFalse(errorMark(out.get(0)));
    }

    /** The record of a call too short to be kept stays on top of the stack, empty. */
    @Test
    public void callAfterAChildCallTooShortToBeKeptMarksTheSpan() {
        enterSpan(OUTER, "APP", 10 * MS);
        th.traceEnter(CALL, 11 * MS);
        th.traceReturn(11 * MS + 10);
        tracer.traceErrorExpected();
        th.traceError(error, 20 * MS);

        assertEquals(1, out.size());
        assertEquals("child call dropped", 0, out.get(0).numChildren());
        assertFalse(errorMark(out.get(0)));
    }

    @Test
    public void enclosingSpanTheExceptionEscapesFromIsMarked() {
        enterSpan(OUTER, "OUTER", 10 * MS);
        enterSpan(INNER, "APP", 11 * MS);
        tracer.traceErrorExpected();
        th.traceError(error, 19 * MS);
        th.traceError(error, 20 * MS);

        assertEquals(2, out.size());
        assertFalse("inner Span", errorMark(out.get(0)));
        assertTrue("outer Span", errorMark(out.get(1)));
    }

    @Test
    public void nestedSpanDoesNotInheritTheCallOfTheEnclosingOne() {
        enterSpan(OUTER, "OUTER", 10 * MS);
        tracer.traceErrorExpected();
        enterSpan(INNER, "APP", 11 * MS);
        th.traceError(error, 19 * MS);
        th.traceReturn(20 * MS);

        assertTrue("inner Span", errorMark(out.get(0)));
        assertFalse("outer Span", errorMark(out.get(1)));
    }

    @Test
    public void errorMarkSetInAnotherWayStillCounts() {
        enterSpan(OUTER, "APP", 10 * MS);
        tracer.newFlags(TraceMarker.ERROR_MARK);
        tracer.traceErrorExpected();
        th.traceError(error, 20 * MS);

        assertTrue(errorMark(out.get(0)));
    }

    @Test
    public void callInAMethodWithoutASpanLeavesTheEnclosingSpanAlone() {
        enterSpan(OUTER, "OUTER", 10 * MS);
        th.traceEnter(CALL, 11 * MS);
        tracer.traceErrorExpected();
        th.traceError(error, 19 * MS);
        th.traceError(error, 20 * MS);

        assertTrue(errorMark(out.get(0)));
    }

    @Test
    public void callOutsideATracedMethodDoesNothing() {
        tracer.traceErrorExpected();
        enterSpan(OUTER, "APP", 10 * MS);
        th.traceError(error, 20 * MS);

        assertTrue(errorMark(out.get(0)));
    }

    @Test
    public void spanInATraceGroupIsJudgedTheSameWay() {
        enterSpan(OUTER, "APP", 10 * MS);
        assertNotNull(th.currentGroup());
        tracer.traceErrorExpected();
        th.traceError(error, 20 * MS);

        assertEquals(1, out.size());
        assertFalse(errorMark(out.get(0)));
    }
}
