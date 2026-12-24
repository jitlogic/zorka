package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** Which records of a trace hold an exception that passed through several calls. */
public class PassedExceptionUnitTest extends ZorkaFixture {

    private static final long MS = 1000000L;

    private final List<TraceRecord> out = new ArrayList<TraceRecord>();
    private LTraceHandler th;
    private long clock;

    public PassedExceptionUnitTest() {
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

    private void enter(int... mids) {
        for (int mid : mids) {
            th.traceEnter(mid, clock += MS);
        }
    }

    private void enterSpan(int mid) {
        enter(mid);
        tracer.traceBegin("APP", 0);
    }

    private void fail(Throwable e, int calls) {
        for (int i = 0; i < calls; i++) {
            th.traceError(e, clock += MS);
        }
    }

    private void ret() {
        th.traceReturn(clock += MS);
    }

    private static TraceRecord lastChild(TraceRecord tr) {
        return tr.getChild(tr.numChildren() - 1);
    }

    @Test
    public void callsThatPassedTheExceptionOnAreMarkedAndHoldNone() {
        enterSpan(1);
        enter(2, 3, 4, 5);
        fail(new IllegalStateException("boom"), 4);
        ret();

        TraceRecord tr = out.get(0).getChild(0);
        for (int mid = 2; mid < 5; mid++, tr = tr.getChild(0)) {
            assertEquals(mid, tr.getMid());
            assertTrue("" + mid, tr.hasFlag(TraceRecord.EXCEPTION_PASS));
            assertNull("" + mid, tr.getException());
        }
        assertEquals("boom", ((SymbolicException) tr.getException()).getMessage());
        assertSame(tr.getException(), out.get(0).getChild(0).findException());
    }

    @Test
    public void wrappingAnExceptionThatWasPassedOnIsMarked() {
        Exception e = new IllegalStateException("boom");
        enterSpan(1);
        enter(2, 3, 4);
        fail(e, 2);
        fail(new RuntimeException("wrapper", e), 1);
        ret();

        TraceRecord wrapper = out.get(0).getChild(0);
        assertTrue(wrapper.hasFlag(TraceRecord.EXCEPTION_WRAP));
        assertEquals("wrapper", ((SymbolicException) wrapper.getException()).getMessage());
    }

    /** The trace has no record of the call that threw, so its caller is the first one that holds the exception. */
    @Test
    public void callerOfACallLeftOutOfAFullTraceHoldsTheException() {
        tracer.setTracerMaxTraceRecords(4);
        try {
            Exception e = new IllegalStateException("caught");
            enterSpan(1);
            enter(2, 3, 4);
            fail(e, 2);
            enter(5);
            fail(new IllegalStateException("boom"), 2);
            ret();
        } finally {
            tracer.setTracerMaxTraceRecords(4096);
        }

        TraceRecord caller = out.get(0).getChild(0);
        assertEquals("the second failed call is left out", 1, caller.numChildren());
        assertFalse(caller.hasFlag(TraceRecord.EXCEPTION_PASS));
        assertEquals("boom", ((SymbolicException) caller.getException()).getMessage());
    }

    /** The trace has no record of the detached Span, so its caller is the first one that holds the exception. */
    @Test
    public void callerOfADetachedSpanHoldsItsException() {
        enterSpan(1);
        enter(2, 3);
        ret();
        enterSpan(4);
        enter(5, 6);
        Exception e = new IllegalStateException("boom");
        fail(e, 2);
        tracer.asyncSpanDetach(new Object());
        assertTrue(th.isDetaching());
        fail(e, 2);
        ret();

        TraceRecord caller = out.get(0).getChild(0);
        assertEquals("only the call that returned", 1, caller.numChildren());
        assertEquals(3, caller.getChild(0).getMid());
        assertFalse(caller.hasFlag(TraceRecord.EXCEPTION_PASS));
        assertNotNull("holds the exception", caller.getException());
    }

    @Test
    public void exceptionOfASubmittedSpanIsNotKeptAlive() throws Exception {
        enterSpan(1);
        enter(2, 3);
        enterSpan(4);
        WeakReference<Throwable> ref = failWithANewException(3);

        for (int i = 0; i < 50 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull("the open trace keeps the exception", ref.get());

        ret();
        TraceRecord span = lastChild(lastChild(lastChild(out.get(1))));
        assertEquals(4, span.getMid());
        assertNotNull(span.getException());
    }

    private WeakReference<Throwable> failWithANewException(int calls) {
        Exception e = new IllegalStateException("boom");
        fail(e, calls);
        return new WeakReference<Throwable>(e);
    }
}
