/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.*;

import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class LTraceHandlerUnitTest extends ZorkaFixture {

    private SymbolRegistry symbols = new SymbolRegistry();
    private List<TraceRecord> records = new ArrayList<TraceRecord>();

    private LTraceHandler b = new LTraceHandler(
            new ZorkaSubmitter<SymbolicRecord>() {
                @Override
                public boolean submit(SymbolicRecord obj) {
                    return records.add((TraceRecord) obj);
                }
            }, symbols, null);

    private static final int MS = 1000000;

    private int c1 = symbols.symbolId("some.Class");
    private int m1 = symbols.symbolId("someMethod");
    private int m2 = symbols.symbolId("otherMethod");
    private int m3 = symbols.symbolId("anotherMethod");
    private int s1 = symbols.symbolId("()V");
    private int t1 = symbols.symbolId("TRACE1");
    private int t2 = symbols.symbolId("TRACE2");
    private int a1 = symbols.symbolId("ATTR1");
    private int a2 = symbols.symbolId("ATTR2");

    private int mi111 = symbols.methodId(new SymbolicMethod(c1,m1,s1));
    private int mi121 = symbols.methodId(new SymbolicMethod(c1,m2,s1));
    private int mi131 = symbols.methodId(new SymbolicMethod(c1,m3,s1));

    private int savedMinTraceCalls;

    @Before
    public void setUp() {
        savedMinTraceCalls = tracer.getTracerMinTraceCalls();
        // TODO get rid of static settings
        tracer.setTracerMaxTraceRecords(4096);
        tracer.setTracerMinMethodTime(250000);
        tracer.setTracerMinTraceTime(50);
    }


    @After
    public void tearDown() {
        tracer.setTracerMinTraceCalls(savedMinTraceCalls);
        tracer.setTracerMaxTraceRecords(4096);
        tracer.setTracerMinMethodTime(250000);
        tracer.setTracerMinTraceTime(50);
        tracer.setTracerExceptionMessageExclude(Collections.<String>emptyList());
    }

    private void checkRC(int recs, int...chld) {
        assertEquals(records.size(), recs);
        if (chld.length > 0) {
            TraceRecord rec = records.get(0);
            for (int c : chld) {
                assertEquals(rec.numChildren(), c);
                rec = rec.getChild(0);
            }
        }
    }

    @Test
    public void testStrayTraceFragment() {
        b.traceEnter(mi111,100 * MS);
        b.traceReturn(200 * MS);

        checkRC(0);
    }


    @Test
    public void testSingleTraceWithOneShortElement() {
        b.traceEnter(mi111,100 * MS);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.traceReturn(100 * MS + 100);

        checkRC(0);
    }


    @Test
    public void testSingleTraceWithOneShortElementAndAlwaysSubmitFlag() {
        b.traceEnter(mi111,10 * MS);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.markTraceFlags(0, TraceMarker.SUBMIT_TRACE);
        b.traceReturn(20 * MS);

        checkRC(1, 0);
    }


    @Test
    public void testAllMethodsSubmitFlag() {
        b.traceEnter(mi111, 10 * MS);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.markTraceFlags(0, TraceMarker.ALL_METHODS);
        b.traceEnter(mi111,20 * MS);
        b.traceReturn(20 * MS + 10);
        b.traceReturn(200 * MS);

        checkRC(1, 1, 0);
    }


    @Test
    public void testForceTraceRecordFlag() {
        b.traceEnter(mi111,10 * MS);
        b.traceBegin(t1,5L, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi121,20 * MS);
        b.markRecordFlags(TraceRecord.FORCE_TRACE);
        b.traceReturn(20 * MS + 10);
        b.traceReturn(200 * MS);

        checkRC(1, 1, 0);
    }

    @Test
    public void testSingleOneElementTrace() {
        b.traceEnter(mi111,100 * MS);
        b.traceBegin(t1, 200L, TraceMarker.DROP_INTERIM);
        b.traceReturn(200 * MS);

        checkRC(1, 0);
    }


    @Test
    public void testSingleTraceWithOneChildElement() {
        b.traceEnter(mi111,100 * MS);
        b.traceBegin(t1, 300L, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi121,200 * MS);
        b.traceReturn(300 * MS);
        b.traceReturn(400 * MS);

        checkRC(1, 1, 0);
        assertEquals(2, records.get(0).getCalls());
    }


    @Test
    public void testTraceWithErrorElement() {
        b.traceEnter(mi111,100 * MS);
        b.traceBegin(t1, 400L, TraceMarker.DROP_INTERIM);
        b.traceError(new Exception("oja!"), 200 * MS);

        checkRC(1, 0);
        assertNotNull(records.get(0).getException());
    }


    @Test
    public void testTraceWithShortErrorChildElement() {
        b.traceEnter(mi111,100 * MS);
        b.traceBegin(t1, 500L, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi121,200 * MS);
        b.traceError(new Exception("oja!"), 200 * MS + 100);
        b.traceReturn(400 * MS);

        checkRC(1, 1, 0);
        assertEquals(2L, records.get(0).getCalls());
    }


    @Test
    public void testMixedTraceWithSomeShortElementsAndSomeErrors() {
        b.traceEnter(mi111,100 * MS);
        b.traceBegin(t1, 600L, TraceMarker.DROP_INTERIM);
        b.setMinimumTraceTime(0);
        b.traceEnter(mi121,110 * MS);
        b.traceReturn(110 * MS + 100);
        b.traceEnter(mi121,120 * MS);
        b.traceReturn(130 * MS);
        b.traceReturn(140 * MS);

        checkRC(1, 1, 0);
        assertEquals(3L, records.get(0).getCalls());
    }


    @Test
    public void testAttrsEncode() throws Exception {
        b.traceEnter(mi111,100 * MS);
        b.traceBegin(t1, 700L, TraceMarker.DROP_INTERIM);
        b.setMinimumTraceTime(0);
        b.newAttr(-1, a1, "some val");
        b.newAttr(-1, a2, "other val");
        b.traceReturn(110 * MS);

        checkRC(1, 0);
        assertEquals(records.get(0).numAttrs(), 2);
    }


    @Test
    public void testSkipTraceRecordsIfNoMarkerIsSet() throws Exception {
        b.traceEnter(mi111,100 * MS);
        b.traceEnter(mi121,100 * MS);

        TraceRecord top = CoreTestUtil.getField(b, "ttop");
        Assert.assertTrue("Trace record top should have no parent.", top.getParent() == null);
    }


    @Test
    public void testTraceRecordLimitHorizontal() throws Exception {
        tracer.setTracerMaxTraceRecords(3);
        tracer.setTracerMinTraceTime(0);

        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);

        b.traceEnter(mi121,3 * MS);
        b.traceReturn(4 * MS);
        b.traceEnter(mi121,5 * MS);
        b.traceReturn(6 * MS);
        b.traceEnter(mi121,7 * MS);
        b.traceReturn(8 * MS);
        b.traceEnter(mi121,9 * MS);
        b.traceReturn(10 * MS);


        TraceRecord top = CoreTestUtil.getField(b, "ttop");
        assertEquals("Should limit to 2 children (plus parent)",
                2, top.numChildren());

        b.traceReturn(11 * MS);

        checkRC(1, 2);
        assertEquals(5L, records.get(0).getCalls());
        assertEquals(TraceMarker.OVERFLOW_FLAG|TraceMarker.DROP_INTERIM|TraceMarker.SENT_MARK, records.get(0).getMarker().getFlags());
    }


    @Test
    public void testTraceRecordLimitVertical() throws Exception {
        tracer.setTracerMaxTraceRecords(3);
        tracer.setTracerMinTraceTime(0);

        // Start new trace
        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);

        // Recursively enter 3 times
        b.traceEnter(mi121,3 * MS);
        b.traceEnter(mi121,4 * MS);
        b.traceEnter(mi121,5 * MS);
        b.traceEnter(mi121,6 * MS);
        b.traceReturn(7 * MS);
        b.traceReturn(8 * MS);
        b.traceReturn(9 * MS);
        b.traceReturn(10 * MS);

        TraceRecord top = CoreTestUtil.getField(b, "ttop");
        assertEquals("Root record of a trace should have one child.", 1, top.numChildren());

        b.traceReturn(11 * MS);

        checkRC(1, 1, 1, 0);
        assertEquals(TraceMarker.OVERFLOW_FLAG|TraceMarker.DROP_INTERIM|TraceMarker.SENT_MARK, records.get(0).getMarker().getFlags());
    }


    @Test
    public void testTraceRecordLimitCrossingMarkers() throws Exception {
        tracer.setTracerMaxTraceRecords(4);
        tracer.setTracerMinTraceTime(0);

        // Start new trace
        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);

        // Start subsequent trace
        b.traceEnter(mi121,3 * MS);
        b.traceBegin(t2, 4 * MS, TraceMarker.DROP_INTERIM);

        // Submit some records, so b will reach limit
        b.traceEnter(mi121,5 * MS);
        b.traceReturn(6 * MS);
        b.traceEnter(mi121,7 * MS);
        b.traceReturn(8 * MS);
        b.traceEnter(mi121,9 * MS);
        b.traceReturn(10 * MS);

        // Return back to trace root frame
        b.traceReturn(11 * MS);

        // Check inner trace
        TraceRecord top = CoreTestUtil.getField(b, "ttop");
        assertEquals("Root record of a trace should have only one child.", 1, top.numChildren());
        checkRC(1, 2, 0);

        records.clear();

        b.traceReturn(16 * MS);

        checkRC(1, 1, 2, 0);

        assertEquals(TraceMarker.OVERFLOW_FLAG|TraceMarker.DROP_INTERIM|TraceMarker.SENT_MARK, records.get(0).getMarker().getFlags());
    }


    @Test
    public void testTraceRecordLimitAfterNestedCallsOutsideTrace() throws Exception {
        tracer.setTracerMaxTraceRecords(10);
        tracer.setTracerMinTraceTime(0);

        long t = 1 * MS;
        for (int i = 0; i < 8; i++) {
            b.traceEnter(mi111, t += MS);
        }
        for (int i = 0; i < 8; i++) {
            b.traceReturn(t += MS);
        }

        flatSpan(t + MS);

        checkRC(1, 9);
    }


    @Test
    public void testTraceRecordLimitAfterNestedErrorsOutsideTrace() throws Exception {
        tracer.setTracerMaxTraceRecords(10);
        tracer.setTracerMinTraceTime(0);

        long t = 1 * MS;
        for (int i = 0; i < 8; i++) {
            b.traceEnter(mi111, t += MS);
        }
        for (int i = 0; i < 8; i++) {
            b.traceError(new Exception("oja!"), t += MS);
        }

        flatSpan(t + MS);

        checkRC(1, 9);
    }


    @Test
    public void testTraceRecordLimitAfterDroppedSpan() throws Exception {
        tracer.setTracerMaxTraceRecords(10);
        tracer.setTracerMinTraceTime(0);

        long t = 1 * MS;
        b.traceEnter(mi111, t);
        b.traceBegin(t1, t + 1, TraceMarker.DROP_INTERIM);
        for (int i = 0; i < 5; i++) {
            b.traceEnter(mi121, t += 2 * MS);
            b.traceReturn(t += MS);
        }
        b.markTraceFlags(0, TraceMarker.DROP_TRACE);
        b.traceReturn(t += MS);
        assertEquals(0, records.size());

        flatSpan(t + MS);

        checkRC(1, 9);
    }


    /** A Span of 50 flat calls of 1 ms each, begun at time t. */
    private void flatSpan(long t) {
        b.traceEnter(mi111, t);
        b.traceBegin(t1, t + 1, TraceMarker.DROP_INTERIM);
        t += 2;
        for (int i = 0; i < 50; i++) {
            b.traceEnter(mi121, t);
            b.traceReturn(t + MS);
            t += 2 * MS;
        }
        b.traceReturn(t);
    }


    @Test
    public void testTraceWithMultipleBeginFlags() {
        tracer.setTracerMinTraceTime(0);

        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceBegin(t2, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceReturn(3 * MS);

        checkRC(1, 0);
        assertEquals(t1, records.get(0).getMarker().getTraceId());
    }


    @Test
    public void testTraceWithTooManyReturns() {
        tracer.setTracerMinTraceTime(0);

        // Submit one frame
        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceReturn(3 * MS);

        // Malicious traceReturn event
        b.traceReturn(4 * MS);

        // Submit another frame
        b.traceEnter(mi111,5 * MS);
        b.traceBegin(t1, 6 * MS, TraceMarker.DROP_INTERIM);
        b.traceReturn(7 * MS);

        checkRC(2);
    }


    @Test
    public void testSingleTraceWithMultipleEmbeddedTracesInside() {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(0);

        // Submit one frame
        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);

        // Start subsequent trace
        b.traceEnter(mi121,3 * MS);
        b.traceBegin(t2, 4 * MS, TraceMarker.DROP_INTERIM);
        b.traceReturn(5 * MS);

        // Single trace should appear on output
        checkRC(1, 0);
        records.clear();

        // Start subsequent trace
        b.traceEnter(mi121,6 * MS);
        b.traceBegin(t2, 7 * MS, 0);
        b.traceReturn(8 * MS);

        checkRC(1, 0);
        records.clear();

        // Return from main frame
        b.traceReturn(9 * MS);

        checkRC(1, 2);
    }


    @Test
    public void testExceptionObjectCleanupAndMarkIfPassedThrough() {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(0);

        Exception e = new Exception("oja!");

        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi111,3 * MS);

        b.traceError(e, 4 * MS);
        b.traceError(e, 5 * MS);

        checkRC(1, 1, 0);

        assertNull(records.get(0).getException());
        assertEquals(TraceRecord.EXCEPTION_PASS | TraceRecord.TRACE_BEGIN, records.get(0).getFlags());
        assertEquals(new SymbolicException(e, symbols, true), records.get(0).getChild(0).getException());
    }


    @Test
    public void testThrowAndWrapExceptionCheckIfWrappingExceptionIsMarked() {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(0);

        Exception e1 = new Exception("oja!");
        Exception e2 = new Exception("OJA!", e1);

        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi121,3 * MS);

        b.traceError(e1, 4 * MS);
        b.traceError(e2, 5 * MS);

        checkRC(1, 1, 0);

        assertEquals(new SymbolicException(e1, symbols, true), records.get(0).getChild(0).getException());
        assertEquals(new SymbolicException(e2, symbols, false), records.get(0).getException());
        assertEquals(TraceRecord.EXCEPTION_WRAP | TraceRecord.TRACE_BEGIN, records.get(0).getFlags());
    }


    @Test
    public void testExceptionWithThrowingGetCauseLeavesNoFrameBehind() {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(0);

        Exception e1 = new Exception("oja!");
        Exception e2 = new RuntimeException("OJA!") {
            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException("hostile");
            }
        };

        b.traceEnter(mi111,1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi121,3 * MS);

        b.traceError(e1, 4 * MS);
        b.traceError(e2, 5 * MS);

        assertEquals(1, records.size());
        SymbolicException exception = (SymbolicException) records.get(0).getException();
        assertEquals(e2.getClass().getName(), symbols.symbolName(exception.getClassId()));

        b.traceEnter(mi131,6 * MS);
        b.traceBegin(t2, 7 * MS, TraceMarker.DROP_INTERIM);
        b.traceReturn(8 * MS);

        assertEquals(2, records.size());
        assertNull(records.get(1).getParent());
        assertEquals(t2, records.get(1).getMarker().getTraceId());
    }


    /** Records a one-method trace that ends with {@code e}, and gives the exception as submitted. */
    private SymbolicException submittedException(Throwable e) {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(0);

        b.traceEnter(mi111, 1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceError(e, 3 * MS);

        assertEquals(1, records.size());
        SymbolicException ret = (SymbolicException) records.get(0).getException();
        assertEquals(e.getClass().getName(), symbols.symbolName(ret.getClassId()));
        assertEquals(e.getStackTrace().length, ret.getStackTrace().length);
        return ret;
    }

    private void excludeMessagesOf(String prefix) {
        tracer.setTracerExceptionMessageExclude(Collections.singletonList(prefix));
    }


    @Test
    public void testExceptionOfAConfiguredClassIsSubmittedWithoutItsMessage() {
        excludeMessagesOf("java.lang.IllegalState");

        SymbolicException ret = submittedException(new IllegalStateException("SECRET", new IOException("disk")));

        assertNull(ret.getMessage());
        assertEquals("java.io.IOException", symbols.symbolName(ret.getCause().getClassId()));
        assertEquals("disk", ret.getCause().getMessage());
    }


    @Test
    public void testWrapperOfAConfiguredExceptionIsSubmittedWithoutMessages() {
        excludeMessagesOf("java.lang.IllegalState");

        SymbolicException ret = submittedException(new RuntimeException(new IllegalStateException("SECRET")));

        assertNull(ret.getMessage());
        assertEquals("java.lang.IllegalStateException", symbols.symbolName(ret.getCause().getClassId()));
        assertNull(ret.getCause().getMessage());
    }


    @Test
    public void testOtherExceptionKeepsItsMessage() {
        excludeMessagesOf("java.lang.IllegalState");

        assertEquals("oja!", submittedException(new Exception("oja!")).getMessage());
    }


    @Test
    public void testEmptyExcludeListKeepsEveryMessage() {
        excludeMessagesOf("java.lang.IllegalState");
        tracer.setTracerExceptionMessageExclude(Collections.<String>emptyList());

        assertEquals("SECRET", submittedException(new IllegalStateException("SECRET")).getMessage());
    }


    @Test
    public void testThrowingGetCauseKeepsTheRecordWhenMessagesAreExcluded() {
        excludeMessagesOf("java.lang.IllegalState");

        SymbolicException ret = submittedException(new RuntimeException("OJA!") {
            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException("hostile");
            }
        });

        assertEquals("OJA!", ret.getMessage());
        assertNull(ret.getCause());
    }


    @Test
    public void testWrappedAndWrappingExceptionInChildAndParentBothLoseTheirMessages() {
        excludeMessagesOf("java.lang.IllegalState");
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(0);

        Exception e1 = new IllegalStateException("SECRET");
        Exception e2 = new RuntimeException("failed: SECRET", e1);

        b.traceEnter(mi111, 1 * MS);
        b.traceBegin(t1, 2 * MS, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi121, 3 * MS);

        b.traceError(e1, 4 * MS);
        b.traceError(e2, 5 * MS);

        assertEquals(TraceRecord.EXCEPTION_WRAP | TraceRecord.TRACE_BEGIN, records.get(0).getFlags());
        assertNull(((SymbolicException) records.get(0).getException()).getMessage());
        assertNull(((SymbolicException) records.get(0).getChild(0).getException()).getMessage());
    }


    @Test
    public void testTimeCalculationAfterShortMethodDrop() {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(10);

        b.traceEnter(mi111,1);
        b.traceBegin(t1, 2, TraceMarker.DROP_INTERIM);

        b.traceEnter(mi121,3);
        b.traceReturn(4);

        b.traceEnter(mi121,10);
        b.traceReturn(25);

        b.traceReturn(56);

        TraceRecord tr = records.get(0);

        assertEquals(3, tr.getCalls());
        assertEquals(15L, tr.getChild(0).getDuration());
    }


    @Test
    public void testTimeCalculationAfterShortInnerMethodDrop() {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(10);

        b.traceEnter(mi111,1);
        b.traceBegin(t1, 2, TraceMarker.DROP_INTERIM);

        b.traceEnter(mi121,2);
        b.traceReturn(3);

        b.traceEnter(mi121,4);
        b.traceEnter(mi121,5);
        b.traceReturn(6);
        b.traceReturn(20);

        b.traceReturn(40);

        checkRC(1, 1, 0);
        assertEquals(16L, records.get(0).getChild(0).getDuration());
    }


    @Test
    public void testMaintainRecordNumCounter() throws Exception {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(10);

        b.traceEnter(mi111,1);
        b.traceBegin(t1, 2, TraceMarker.DROP_INTERIM);
        assertEquals((Integer)1, CoreTestUtil.getField(b, "numRecords"));

        b.traceEnter(mi121,2);
        assertEquals((Integer)2, CoreTestUtil.getField(b, "numRecords"));

        b.traceReturn(3);
        assertEquals((Integer)1, CoreTestUtil.getField(b, "numRecords"));

        b.traceEnter(mi121,4);
        assertEquals((Integer)2, CoreTestUtil.getField(b, "numRecords"));

        b.traceEnter(mi121,5);
        assertEquals((Integer)3, CoreTestUtil.getField(b, "numRecords"));

        b.traceReturn(6);
        assertEquals((Integer)2, CoreTestUtil.getField(b, "numRecords"));

        b.traceReturn(20);
        assertEquals((Integer)2, CoreTestUtil.getField(b, "numRecords"));

        b.traceReturn(40);
        assertEquals((Integer)0, CoreTestUtil.getField(b, "numRecords"));

        b.traceEnter(mi111,41);
        assertEquals((Integer)1, CoreTestUtil.getField(b, "numRecords"));
    }


    @Test
    public void testFilterOutShortInterimMethods() {
        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(10);

        b.traceEnter(mi111,1);
        b.traceBegin(t1, 2, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi121,2);
        b.traceEnter(mi131,3);

        b.traceReturn(20);
        b.traceReturn(21);
        b.traceReturn(22);

        checkRC(1, 1, 0);
        assertEquals(3L, records.get(0).getCalls());
        assertEquals(TraceRecord.DROPPED_PARENT, records.get(0).getChild(0).getFlags());
    }


    @Test
    public void testProperExceptionCleanupAfterTraceExit() {

        tracer.setTracerMinTraceTime(0);
        tracer.setTracerMinMethodTime(10);

        b.traceError(new Exception("oja!"), 300);
        b.traceEnter(mi111,100);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.traceReturn(200);

        assertEquals(1, records.size());
        assertNull(records.get(0).getException());
    }


    @Test
    public void testTraceDropFlag() {
        b.traceEnter(mi111,10 * MS);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.markTraceFlags(0, TraceMarker.DROP_TRACE);
        b.traceReturn(20 * MS);

        assertEquals(0, records.size());
    }


    @Test
    public void testTraceAttrReusableRecordBug() {
        tracer.setTracerMinTraceTime(0);

        b.traceEnter(mi111,10 * MS);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi111,10 * MS + 1);
        b.traceReturn(10 * MS + 2);
        b.newAttr(-1, 1, "oja!");
        b.traceReturn(20 * MS);

        checkRC(1, 0);
        assertEquals(1, records.get(0).numAttrs());
    }

    @Test
    public void testTraceSubmitWhenMinTraceCallsExceeded() {
        tracer.setTracerMinMethodTime(10);
        tracer.setTracerMinTraceCalls(3);

        b.traceEnter(mi111,100L);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi111,110L);
        b.traceEnter(mi111,120L);
        b.traceReturn(130L);
        b.traceReturn(140L);
        b.traceReturn(150L);

        assertEquals(1, records.size());
    }

    @Test
    public void testTraceSubmitWhenMinTraceCallsNotExceeded() {
        tracer.setTracerMinMethodTime(10);
        tracer.setTracerMinTraceCalls(3);

        b.traceEnter(mi111,100L);
        b.traceBegin(t1, 100L, TraceMarker.DROP_INTERIM);
        b.traceEnter(mi111,110L);
        b.traceReturn(140L);
        b.traceReturn(150L);

        assertEquals(0, records.size());
    }

}
