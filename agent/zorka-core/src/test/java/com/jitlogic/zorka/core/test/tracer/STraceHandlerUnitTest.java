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

import com.jitlogic.zorka.common.cbor.CBOR;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.stracer.STraceBufChunk;
import com.jitlogic.zorka.core.spy.stracer.STraceBufManager;
import com.jitlogic.zorka.core.test.spy.support.cbor.TestTraceBufOutput;
import com.jitlogic.zorka.core.test.spy.support.cbor.TestSTraceHandler;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import com.jitlogic.zorka.core.util.ZorkaUnsafe;
import org.junit.After;

import org.junit.Before;
import org.junit.Ignore;
import org.junit.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.test.spy.support.cbor.STTrcTestUtils.chunksCount;
import static com.jitlogic.zorka.core.test.spy.support.cbor.STTrcTestUtils.chunksMerge;
import static com.jitlogic.zorka.core.test.spy.support.cbor.STTrcTestUtils.decodeTrace;
import static com.jitlogic.zorka.core.test.spy.support.cbor.STTrcTestUtils.mkString;
import static org.junit.Assert.*;

public class STraceHandlerUnitTest extends ZorkaFixture {

    private SymbolRegistry symbols = new SymbolRegistry();

    private STraceBufManager bm = new STraceBufManager(128, 4);
    private TestTraceBufOutput o = new TestTraceBufOutput();
    private TestSTraceHandler r;

    @Before
    public void setUp() {
        TraceHandler.setMinMethodTime(4 * 65536);
        r = new TestSTraceHandler(bm,symbols,o);
    }

    @After
    public void tearDown() {
        tracer.setTracerMinMethodTime(250000);
        tracer.setTracerMinTraceTime(50);
        tracer.setTracerExceptionMessageExclude(Collections.<String>emptyList());
    }

    private static Object l(Object...args) {
        return Arrays.asList(args);
    }

    private static Map m(Object...args) {
        return ZorkaUtil.map(args);
    }


    @Test
    public void testStrayShortTraceFragment(){
        r.traceEnter(10, 1<<16);
        r.traceReturn(3<<16);

        assertNull(o.getChunks());

        assertEquals(1, bm.getNGets());
        assertEquals(0, bm.getNputs());
    }

    @Test
    public void traceBeginIfNoneBeginsOnlyOnAFrameWithoutASpan() {
        assertFalse("no frame", r.traceBeginIfNone(1, 11, 0));

        r.traceEnter(10, 1<<16);
        assertTrue(r.traceBeginIfNone(1, 11, 0));
        assertFalse("has one", r.traceBeginIfNone(2, 12, 0));
        assertTrue(r.isInTrace(1));
        assertFalse(r.isInTrace(2));

        r.traceEnter(11, 2<<16);
        assertTrue("nested frame", r.traceBeginIfNone(2, 12, 0));
        assertTrue(r.isInTrace(2));
    }

    @Test
    public void testStrayLongTraceFragment(){
        r.traceEnter(10, 1<<16);
        r.traceReturn(9<<16);

        assertNull(o.getChunks());

        assertEquals(1, bm.getNGets());
        assertEquals(0, bm.getNputs());
    }

    @Test
    public void testTraceErrorWithHostileExceptionRecordsTheSameTraceAsWithAPlainOne() {
        Exception plain = new Exception((String) null);
        plain.setStackTrace(new StackTraceElement[0]);
        Exception hostile = new Exception() {
            @Override
            public String getMessage() {
                throw new IllegalStateException("hostile");
            }

            @Override
            public StackTraceElement[] getStackTrace() {
                throw new IllegalStateException("hostile");
            }
        };

        assertEquals(chunksCount(traceOfFailedCall(plain)), chunksCount(traceOfFailedCall(hostile)));
    }

    private STraceBufChunk traceOfFailedCall(Throwable e) {
        TestTraceBufOutput out = new TestTraceBufOutput();
        TestSTraceHandler handler = new TestSTraceHandler(bm, symbols, out);
        handler.setMinimumTraceTime(0);
        handler.traceEnter(10, 1<<16);
        handler.traceBegin(1, 11, 0);
        handler.traceError(e, 9<<16);
        assertNotNull(out.getChunks());
        return out.getChunks();
    }

    @Test
    public void testTraceExceptionOfAConfiguredClassHasAnEmptyMessage() {
        Exception e = new RuntimeException("SECRET");
        String kept = bytesOf(traceOfFailedCall(e));

        tracer.setTracerExceptionMessageExclude(Collections.singletonList("java.lang.Runtime"));
        String hidden = bytesOf(traceOfFailedCall(e));

        // same class, stack and structure; a CBOR text string of 6 bytes (0x66) became an empty one (0x60)
        String message = "66" + ZorkaUtil.hex("SECRET".getBytes(StandardCharsets.UTF_8));
        assertTrue(kept.contains(message));
        assertEquals(kept.replace(message, "60"), hidden);
    }

    /** Hex of the stream, with the random span id of traceBegin cut out. */
    private static String bytesOf(STraceBufChunk chunks) {
        return ZorkaUtil.hex(chunksMerge(chunks)).replaceAll("(c5830b01)[13]b.{16}", "$1");
    }

    private static final String TRACE_WITH_IN_ATTR =
        "c3820a1a00010000" + "c5830b01" + "c682186362696e" + "c4821a0009000001ff";

    /**
     * A method 10 with a traceBegin and an attribute "in", flushed by its return. A stray attribute
     * (no frame on the stack) is set before it, on a new handler or after a finished method.
     */
    private static String traceWithStrayAttr(Integer strayTraceId, boolean afterFinishedMethod) {
        TestTraceBufOutput out = new TestTraceBufOutput();
        TestSTraceHandler h = new TestSTraceHandler(new STraceBufManager(128, 4), new SymbolRegistry(), out);
        h.setMinimumTraceTime(0);
        if (afterFinishedMethod) {
            h.traceEnter(9, 1<<16);
            h.traceReturn(9<<16);
        }
        if (strayTraceId != null) {
            h.newAttr(strayTraceId, 99, "abc");
        }
        h.traceEnter(10, 1<<16);
        h.traceBegin(1, 11, 0);
        h.newAttr(-1, 99, "in");
        h.traceReturn(9<<16);
        return bytesOf(out.getChunks());
    }

    @Test
    public void traceWithoutAStrayAttrHasTheExpectedBytes() {
        assertEquals(TRACE_WITH_IN_ATTR, traceWithStrayAttr(null, false));
        assertEquals(TRACE_WITH_IN_ATTR, traceWithStrayAttr(null, true));
    }

    @Test
    public void strayAttrOnANewHandlerIsDroppedAndTheNextTraceIsUnchanged() {
        assertEquals(TRACE_WITH_IN_ATTR, traceWithStrayAttr(-1, false));
        assertEquals(TRACE_WITH_IN_ATTR, traceWithStrayAttr(7, false));
    }

    @Test
    public void strayAttrAfterAFinishedMethodIsDroppedAndTheNextTraceIsUnchanged() {
        assertEquals(TRACE_WITH_IN_ATTR, traceWithStrayAttr(-1, true));
        assertEquals(TRACE_WITH_IN_ATTR, traceWithStrayAttr(7, true));
    }

    @Test
    public void attrInsideATracedMethodIsWrittenAsBefore() {
        r.traceEnter(10, 1<<16);
        r.traceEnter(11, 2<<16);
        r.newAttr(-1, 99, "abc");
        r.traceReturn(3<<16);
        r.flush();

        assertEquals("c3820a1a00010000" + "c3820b1a00020000" + "c682186363616263" + "c4821a0003000001ff",
            bytesOf(o.getChunks()));
    }

    /** Hex of the stream of a handler that enters one method, stores one attribute and is flushed. */
    private String attrBytes(int traceId, Object value) {
        TestTraceBufOutput out = new TestTraceBufOutput();
        TestSTraceHandler handler = new TestSTraceHandler(bm, symbols, out);
        handler.traceEnter(10, 1<<16);
        handler.newAttr(traceId, 99, value);
        handler.flush();
        return ZorkaUtil.hex(chunksMerge(out.getChunks()));
    }

    /** Start of the traced method. */
    private static final String FRAME = "c3820a1a00010000";

    /** Frame and header of attribute 99 of the current trace. */
    private static final String ATTR = FRAME + "c6821863";

    @Test
    public void testSupportedAttrValuesKeepTheirBytes() {
        assertEquals(ATTR + "f6", attrBytes(-1, null));
        assertEquals(ATTR + "22", attrBytes(-1, (byte) -3));
        assertEquals(ATTR + "19012c", attrBytes(-1, (short) 300));
        assertEquals(ATTR + "1a00011170", attrBytes(-1, 70000));
        assertEquals(ATTR + "3a7fffffff", attrBytes(-1, Integer.MIN_VALUE));
        assertEquals(ATTR + "1b000000012a05f200", attrBytes(-1, 5000000000L));
        assertEquals(ATTR + "3b000000012a05f1ff", attrBytes(-1, -5000000000L));
        assertEquals(ATTR + "f5", attrBytes(-1, true));
        assertEquals(ATTR + "f4", attrBytes(-1, false));
        assertEquals(ATTR + "fa3fc00000", attrBytes(-1, 1.5f));
        assertEquals(ATTR + "fb4004000000000000", attrBytes(-1, 2.5d));
        assertEquals(ATTR + "ff", attrBytes(-1, CBOR.BREAK));
        assertEquals(ATTR + "f7", attrBytes(-1, CBOR.UNKNOWN));
        assertEquals(ATTR + "63616263", attrBytes(-1, "abc"));
        assertEquals(ATTR + "82016162", attrBytes(-1, l(1, "b")));
        assertEquals(ATTR + "a261610102826178f6",
            attrBytes(-1, ZorkaUtil.lmap("a", 1, 2, l("x", null))));
    }

    @Test
    public void testAttrOfAGivenTraceKeepsItsBytes() {
        assertEquals(FRAME + "c683071863f6", attrBytes(7, null));
    }

    @Test
    public void testLongStringAttrSpansChunksAndIsCut() {
        String s = mkString(300);
        assertEquals(ATTR + "79012c" + ZorkaUtil.hex(s.getBytes()), attrBytes(-1, s));

        String cut = mkString(8189) + "...";
        assertEquals(ATTR + "792000" + ZorkaUtil.hex(cut.getBytes()), attrBytes(-1, mkString(9000)));
    }

    @Test
    public void testUnsupportedAttrValueIsStoredAsText() {
        assertEquals(attrBytes(-1, "<ERR: hostile>"), attrBytes(-1, new GlueFixtures.Hostile()));
        assertEquals(attrBytes(-1, "c"), attrBytes(-1, 'c'));
        assertEquals(attrBytes(-1, "1.5"), attrBytes(-1, new BigDecimal("1.5")));
        assertEquals(attrBytes(-1, "null"), attrBytes(-1, printedAs(null)));
        assertEquals(attrBytes(-1, mkString(9000)), attrBytes(-1, printedAs(mkString(9000))));
    }

    @Test
    public void testUnsupportedElementsOfListsAndMapsAreStoredAsText() {
        assertEquals(attrBytes(-1, l(1, "c", "<ERR: hostile>")),
            attrBytes(-1, l(1, 'c', new GlueFixtures.Hostile())));
        assertEquals(attrBytes(-1, m("k", "c")), attrBytes(-1, m("k", 'c')));
    }

    @Test
    public void testListThatCannotBeReadIsStoredAsText() {
        List<Object> lazy = new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                if (index == 1) throw new IllegalStateException("lazy");
                return index;
            }

            @Override
            public int size() {
                return 3;
            }
        };

        assertEquals(attrBytes(-1, "<ERR: lazy>"), attrBytes(-1, lazy));
    }

    @Test
    public void testListThatContainsItselfIsStoredAsText() {
        List<Object> self = new ArrayList<Object>();
        self.add(self);
        self.add(self);

        assertEquals(attrBytes(-1, "[(this Collection), (this Collection)]"), attrBytes(-1, self));
    }

    private static Object printedAs(final String text) {
        return new Object() {
            @Override
            public String toString() {
                return text;
            }
        };
    }

    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceSingleCallWithSingleMethod() throws Exception {

        r.setMinimumTraceTime(0);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceReturn(9<<16);

        assertEquals(1, chunksCount(o.getChunks()));

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 9L, "calls", 1L,
            "begin", m("_", "B", "clock", 11)), decodeTrace(o.getChunks()));
    }

    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceSingleCallWithTwoMethods() throws Exception {
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.traceReturn(8<<16);
        r.traceReturn(9<<16);


        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 9L, "calls", 2L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "tstart", 3L, "tstop", 8L, "calls", 1L))
        ), decodeTrace(o.getChunks()));
    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceSingleCallWithSkippedMethod() throws Exception {
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.traceReturn(6<<16);
        r.traceReturn(9<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 9L, "calls", 2L,
            "begin", m("_", "B", "clock", 11)
        ), decodeTrace(o.getChunks()));
    }

    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceSampleMethodCallsWithSomeAttributes() throws Exception {
        r.setMinimumTraceTime(0);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.newAttr(-1, 99, "OJAAA!");
        r.traceReturn(9<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 9L, "calls", 1L,
            "begin", m("_", "B", "clock", 11),
            "attrs", m(99, "OJAAA!")),
            decodeTrace(o.getChunks()));
    }

    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceSampleMethodCallWithAttrsBelowTraceBegin() throws Exception {
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.newAttr(-1, 99, "OJAAA!");
        r.traceReturn(8<<16);
        r.traceReturn(9<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 9L, "calls", 2L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "tstart", 3L, "tstop", 8L,
                            "calls", 1L, "attrs", m(99, "OJAAA!")))
        ), decodeTrace(o.getChunks()));
    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testIfAttrsForceMethodNotToBeExcludedInTraceTransitiveness() throws Exception {
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.traceEnter(14, 4<<16);
        r.newAttr(-1, 99, "OJAAA!");
        r.traceReturn(9<<16);
        r.traceReturn(10<<16);
        r.traceReturn(11<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 11L, "calls", 3L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "tstart", 3L, "tstop", 10L, "calls", 2L,
                "children", l(m("_", "T", "method", 14L, "tstart", 4L, "tstop", 9L, "calls", 1L,
                    "attrs", m(99, "OJAAA!")))))
        ), decodeTrace(o.getChunks()));
    }


    private Map errorToMap(Throwable e) {
        List<Object> stack = new ArrayList<Object>();
        for (int i = 0; i < e.getStackTrace().length; i++) {
            StackTraceElement se = e.getStackTrace()[i];
            stack.add(l(
                symbols.symbolId(se.getClassName()),
                symbols.symbolId(se.getMethodName()),
                symbols.symbolId(se.getFileName()),
                se.getLineNumber() > 0 ? se.getLineNumber() : 0));
        }
        return m(
            "_", "E",
            "id", System.identityHashCode(e),
            "class", symbols.symbolId(e.getClass().getName()),
            "message", e.getMessage(), "stack", stack);
    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceException() throws Exception {
        Exception e = new RuntimeException("test");
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceError(e, 8<<16);

        assertEquals(
            m("_", "T", "method", 10L, "tstart", 1L, "tstop", 8L, "calls", 1L,
                "begin", m("_", "B", "clock", 11),
                "error", errorToMap(e)),
            decodeTrace(o.getChunks()));
    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceExceptionInRecursiveMethodWithTransitiveness() throws Exception {
        Exception e = new RuntimeException("test");
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.traceEnter(14, 4<<16);
        r.traceError(e, 9<<16);
        r.traceReturn(10<<16);
        r.traceReturn(11<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 11L, "calls", 3L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "tstart", 3L, "tstop", 10L, "calls", 2L,
                "children", l(m("_", "T", "method", 14L, "tstart", 4L, "tstop", 9L, "calls", 1L,
                    "error", errorToMap(e)))))),
            decodeTrace(o.getChunks()));
    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceExceptionInRecursiveMethodWithTransitivenessWithAttr() throws Exception {
        Exception e = new RuntimeException("test");
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.traceEnter(14, 4<<16);
        r.newAttr(-1, 99, "OJAAA!");
        r.traceError(e, 9<<16);
        r.traceReturn(10<<16);
        r.traceReturn(11<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 11L, "calls", 3L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "tstart", 3L, "tstop", 10L, "calls", 2L,
                "children", l(m("_", "T", "method", 14L, "tstart", 4L, "tstop", 9L, "calls", 1L,
                    "error", errorToMap(e), "attrs", m(99, "OJAAA!")))))
        ), decodeTrace(o.getChunks()));
    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceExceptionCompression() throws Exception {
        Exception e = new RuntimeException("test");
        int id = System.identityHashCode(e);
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.traceEnter(14, 4<<16);
        r.traceError(e, 9<<16);
        r.traceError(e, 10<<16);
        r.traceReturn(11<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 11L, "calls", 3L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "tstart", 3L, "tstop", 10L, "calls", 2L,
                "error", m("_", "E", "id", id),
                "children", l(m("_", "T", "method", 14L, "tstart", 4L, "tstop", 9L, "calls", 1L,
                    "error", errorToMap(e)))))
        ), decodeTrace(o.getChunks()));
    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testTraceExceptionCompressCause() throws Exception {
        Exception e1 = new RuntimeException("test1");
        Exception e2 = new RuntimeException("test2", e1);

        int i1 = System.identityHashCode(e1);
        int i2 = System.identityHashCode(e2);

        Map em1 = errorToMap(e1);
        Map em2 = errorToMap(e2);

        // TODO em2.put("cause", m("_", "E", "id", i1));

        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        r.traceEnter(14, 4<<16);
        r.traceError(e1, 9<<16);
        r.traceError(e2, 10<<16);
        r.traceReturn(11<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 11L, "calls", 3L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "tstart", 3L, "tstop", 10L, "calls", 2L,
                "error", em2,
                "children", l(m("_", "T", "method", 14L, "tstart", 4L, "tstop", 9L, "calls", 1L,
                    "error",em1))))
        ), decodeTrace(o.getChunks()));
    }

    @Ignore("TBD fix streaming tracer later") @Test
    public void testDisableEnableTracer() throws Exception {
        r.setMinimumTraceTime(5);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.disable();
        r.traceEnter(12, 3<<16);
        r.traceReturn(8<<16);
        r.enable();
        r.traceReturn(9<<16);

        assertEquals(1, chunksCount(o.getChunks()));

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 9L, "calls", 1L,
            "begin", m("_", "B", "clock", 11)),
            decodeTrace(o.getChunks()));

    }


    @Ignore("TBD fix streaming tracer later") @Test
    public void testSimpleTraceBufOverflowAndReturnWithMethodHalfDrop() throws Exception {
        r.setMinimumTraceTime(5);
        String s = mkString(104);

        r.traceEnter(10, 1<<16);
        r.traceBegin(1, 11, 0);
        r.traceEnter(12, 3<<16);
        assertEquals(1, chunksCount((STraceBufChunk)ObjectInspector.getField(r, "chunk")));
        r.newAttr(-1, 1, s);
        assertEquals(2, chunksCount((STraceBufChunk)ObjectInspector.getField(r, "chunk")));
        r.traceReturn(6<<16);
        r.traceReturn(9<<16);

        assertEquals(m(
            "_", "T", "method", 10L, "tstart", 1L, "tstop", 9L, "calls", 2L,
            "begin", m("_", "B", "clock", 11),
            "children", l(m("_", "T", "method", 12L, "calls", 1L, "tstart", 3L, "tstop", 6L, "attrs", m(1, s)))
        ), decodeTrace(o.getChunks()));
    }

    // TODO test embedded trace with and without automatic flush

    // TODO test forced trace submission;

    // TODO test forced trace flush;

    // TODO test test for embedded trace;

    // TODO test for forced flush of embedded trace;

    // TODO test for automatic flush of embedded trace;

    // TODO test for dropping partially sent trace;

    // TODO test for proper buffer queuing;

    // TODO test for automatic flush of queued buffers;

    // TODO test assigning attributes to specific traces;

    // TODO test for automatic flush after selected timeout - triggered from instrumentation;

    // TODO test for automatic flush after selected timeout - triggered from external thread;


    public void slowLongWriter(byte[] b, long v) {
        for (int pos = 0; pos < b.length; pos += 8) {
            b[pos] = (byte)((v>>56)&0xff);
            b[pos+1] = (byte)((v>>48)&0xff);
            b[pos+2] = (byte)((v>>40)&0xff);
            b[pos+3] = (byte)((v>>32)&0xff);
            b[pos+4] = (byte)((v>>24)&0xff);
            b[pos+5] = (byte)((v>>16)&0xff);
            b[pos+6] = (byte)((v>>8)&0xff);
            b[pos+7] = (byte)(v&0xff);
        }
    }

}
