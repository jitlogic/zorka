package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.test.support.ObjectWalk;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.getField;
import static org.junit.Assert.*;

/**
 * What the Local Tracer keeps for an open trace (a parked request holds one): few and small objects; and the views of
 * a record's attributes and children behave like the collections they stand for.
 */
public class TraceRecordMemoryUnitTest extends ZorkaFixture {

    private static final int DEPTH = 20;
    private static final int ATTRS = 14;
    private static final String VALUE = "value";

    private LTraceHandler h;
    private long clock = 1000;

    public TraceRecordMemoryUnitTest() {
        configProperties.setProperty("tracer.type", "local");
    }

    @Before
    public void setUpHandler() {
        h = (LTraceHandler) agentInstance.getTracer().getHandler();
    }

    /** Opens a trace DEPTH frames deep: ATTRS attributes on the outermost, one finished call kept in each. */
    private TraceRecord openTrace() throws Exception {
        for (int d = 0; d < DEPTH; d++) {
            h.traceEnter(1000 + d, clock++);
            if (d == 0) {
                h.traceBegin(500, 1L, 0);
                for (int a = 0; a < ATTRS; a++) h.newAttr(-1, 1000 + a, VALUE);
            }
            h.traceEnter(2000 + d, clock++);
            h.markRecordFlags(TraceRecord.FORCE_TRACE);
            h.traceReturn(clock++);
        }
        return getField(h, "ttop");
    }

    @Test
    public void openTraceHoldsFewObjects() throws Exception {
        TraceRecord top = openTrace();
        assertEquals("calls kept in the innermost frame", 1, h.realTop().numChildren());

        ObjectWalk trace = ObjectWalk.from(top);

        for (Class<?> boxed : new Class<?>[] { Integer.class, Map.Entry.class, Map.class, ArrayList.class }) {
            assertEquals(boxed.getName(), Collections.emptyList(), trace.instancesOf(boxed));
        }
        // the last finished call left no empty record behind: its record went into the tree
        assertEquals(2 * DEPTH, trace.instancesOf(TraceRecord.class).size());
        int details = DEPTH, childArrays = DEPTH, attrArrays = 2, marker = 1, value = 1;
        assertEquals("objects", 2 * DEPTH + details + childArrays + attrArrays + marker + value, trace.size());
    }

    @Test
    public void openFrameWithoutAttributesAndCallsIsOneObjectOf64Bytes() {
        TraceRecord tr = new TraceRecord(null);
        assertEquals(1, ObjectWalk.from(tr).size());

        int size = 12; // object header, compressed class pointer
        for (Field f : TraceRecord.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            size += f.getType() == long.class || f.getType() == double.class ? 8 : 4;
        }
        assertTrue("bytes: " + size, size <= 64);
    }

    @Test
    public void spanContextWithoutBaggageIsOneObject() {
        DTraceContext parent = LTraceHandler.spanContext(null);
        DTraceContext child = LTraceHandler.spanContext(parent);

        assertEquals(1, ObjectWalk.from(parent).size());
        assertEquals(1, ObjectWalk.from(child).size());
        assertEquals(Collections.<String, String>emptyMap(), child.getBaggage());
    }

    @Test
    public void copiedContextSharesTheBaggage() {
        DTraceContext orig = LTraceHandler.spanContext(null);
        DTraceContext copy = new DTraceContext(orig);

        orig.getBaggage().put("user", "bob");

        assertEquals("bob", copy.getBaggage().get("user"));
    }

    private static void assertSameMap(Map<Integer, Object> expected, TraceRecord tr) {
        Map<Integer, Object> attrs = tr.getAttrs();
        assertEquals(expected, attrs);
        assertEquals(expected.size(), attrs.size());
        assertEquals(expected.size(), tr.numAttrs());
        assertEquals("order", new ArrayList<Integer>(expected.keySet()), new ArrayList<Integer>(attrs.keySet()));
        assertEquals("values", new ArrayList<Object>(expected.values()), new ArrayList<Object>(attrs.values()));
        for (Integer k : expected.keySet()) {
            assertEquals(expected.get(k), attrs.get(k));
            assertEquals(expected.get(k), tr.getAttr(k));
            assertTrue(attrs.containsKey(k));
        }
        assertFalse(attrs.containsKey(-7));
        assertNull(tr.getAttr(-7));
        assertNull(attrs.get("name"));
    }

    @Test
    public void attributesKeepOrderAndLastValueAtAnyNumber() {
        TraceRecord tr = new TraceRecord(null);
        Map<Integer, Object> expected = new LinkedHashMap<Integer, Object>();
        assertNull(tr.getAttrs());

        for (int i = 0; i < 40; i++) {
            int id = 5000 - 37 * i;
            tr.setAttr(id, "v" + i);
            expected.put(id, "v" + i);
            tr.setAttr(5000, "again" + i); // keeps its place
            expected.put(5000, "again" + i);
            assertSameMap(expected, tr);
        }
        tr.setAttr(5000, null);
        expected.put(5000, null);
        assertSameMap(expected, tr);
    }

    @Test
    public void attributeMapIsALiveView() {
        TraceRecord tr = new TraceRecord(null);
        tr.setAttr(1, "a");
        Map<Integer, Object> attrs = tr.getAttrs();

        tr.setAttr(1, "b");
        tr.setAttr(2, "c");

        assertEquals("{1=b, 2=c}", attrs.toString());
    }

    @Test
    public void childrenKeepOrderAndParent() {
        TraceRecord tr = new TraceRecord(null);
        assertNull(tr.getChildren());
        assertNull(tr.getChild(0));

        List<TraceRecord> expected = new ArrayList<TraceRecord>();
        for (int i = 0; i < 9; i++) {
            TraceRecord c = new TraceRecord(null);
            tr.addChild(c);
            expected.add(c);
            assertSame(tr, c.getParent());
        }

        assertEquals(9, tr.numChildren());
        assertEquals(expected, tr.getChildren());
        assertSame(expected.get(8), tr.getChild(8));
        assertNull(tr.getChild(9));
    }

    @Test
    public void flagsAndErrorsDoNotTouchEachOther() {
        TraceRecord tr = new TraceRecord(null);
        tr.markFlag(TraceRecord.TRACE_BEGIN | TraceRecord.FORCE_TRACE);
        tr.setErrors(3);
        assertEquals(3, tr.getErrors());
        assertEquals(TraceRecord.TRACE_BEGIN | TraceRecord.FORCE_TRACE, tr.getFlags());
        assertFalse(tr.hasFlag(TraceRecord.OVERFLOW_FLAG));

        tr.setErrors(1L << 40);
        assertEquals("kept at the maximum", 16777215, tr.getErrors());
        tr.setFlags(TraceRecord.DROPPED_PARENT);
        assertEquals(TraceRecord.DROPPED_PARENT, tr.getFlags());
        assertEquals(16777215, tr.getErrors());
    }

    @Test
    public void idsAreSetOneByOne() {
        TraceRecord tr = new TraceRecord(null);
        assertEquals(0, tr.getClassId() + tr.getMethodId() + tr.getSignatureId());
        tr.setClassId(1);
        tr.setMethodId(2);
        TraceRecord copy = tr.copy();
        tr.setSignatureId(3);
        assertEquals("1 2 3", tr.getClassId() + " " + tr.getMethodId() + " " + tr.getSignatureId());
        assertEquals("a copy keeps its ids", 0, copy.getSignatureId());
    }
}
