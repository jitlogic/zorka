package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Span links: {@code Tracer.link} and {@code Tracer.linkFrom} on the local tracer. */
public class SpanLinksUnitTest extends ZorkaFixture {

    private static final String TID = "0af7651916cd43dd8448eb211c80319c";

    private LTraceHandler th;

    @Before
    public void begin() {
        th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 24L, 0);
    }

    private static String spanId(int i) {
        return String.format("%016x", 0x1000 + i);
    }

    private Object links() {
        return th.realTop().getAttr(sid("zorka.links"));
    }

    private Object dropped() {
        return th.realTop().getAttr(sid("zorka.links.dropped"));
    }

    private static Map<String, String> carrierOf(String traceparent) {
        Map<String, String> c = new HashMap<String, String>();
        if (traceparent != null) c.put("traceparent", traceparent);
        return c;
    }

    @Test
    public void linksAreKeptInArrivalOrderAsTraceAndSpanId() {
        tracer.link(TID, spanId(1));
        tracer.link(TID.toUpperCase(), spanId(2));

        assertEquals(TID + "-" + spanId(1) + " " + TID + "-" + spanId(2), links());
        assertNull(dropped());
    }

    @Test
    public void sixteenLinksAreKeptWithoutDroppedAttribute() {
        for (int i = 0; i < 16; i++) tracer.link(TID, spanId(i));

        assertEquals(16, links().toString().split(" ").length);
        assertNull(dropped());
    }

    @Test
    public void twentyLinksLeaveSixteenInCallOrderAndCountFourDropped() {
        List<String> expected = new ArrayList<String>();
        for (int i = 0; i < 20; i++) {
            tracer.link(TID, spanId(i));
            if (i < 16) expected.add(TID + "-" + spanId(i));
        }

        assertEquals(expected, Arrays.asList(links().toString().split(" ")));
        assertEquals(4, dropped());
    }

    @Test
    public void aRepeatedLinkIsKeptOnce() {
        tracer.link(TID, spanId(1));
        tracer.link(TID, spanId(2));
        tracer.link(TID.toUpperCase(), spanId(1));
        tracer.link(TID, spanId(2));

        assertEquals(TID + "-" + spanId(1) + " " + TID + "-" + spanId(2), links());
        assertNull(dropped());
    }

    @Test
    public void aRepeatOfAKeptLinkIsNotCountedAsDropped() {
        for (int i = 0; i < 16; i++) tracer.link(TID, spanId(i));
        tracer.link(TID, spanId(0));
        tracer.link(TID, spanId(15));

        assertEquals(16, links().toString().split(" ").length);
        assertNull(dropped());
    }

    @Test
    public void aLinkThatIsOnlyPartOfAKeptOneIsAdded() {
        String shortTid = TID.substring(16); // a 64-bit trace id, the tail of the 128-bit one

        tracer.link(TID, spanId(1));
        tracer.link(shortTid, spanId(1));

        assertEquals(TID + "-" + spanId(1) + " " + shortTid + "-" + spanId(1), links());
    }

    @Test
    public void nullOrEmptyIdIsIgnored() {
        tracer.link(null, spanId(1));
        tracer.link(TID, null);
        tracer.link("", spanId(1));
        tracer.link(TID, "");

        assertNull(links());
    }

    @Test
    public void linkWithoutSpanDoesNothing() {
        th.traceReturn(100L);
        th.traceReturn(100L);

        tracer.link(TID, spanId(1)); // must not throw
    }

    @Test
    public void linkFromListAddsOneLinkPerCarrierWithContext() {
        List<Object> carriers = new ArrayList<Object>();
        carriers.add(carrierOf("00-" + TID + "-" + spanId(1) + "-01"));
        carriers.add(carrierOf(null));
        carriers.add(carrierOf("00-" + TID + "-" + spanId(3) + "-01"));
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("C", carriers);

        tracer.linkFrom("C", new MapCarrierAccess()).process(rec);

        assertEquals(TID + "-" + spanId(1) + " " + TID + "-" + spanId(3), links());
    }

    @Test
    public void linkFromSingleCarrierAddsOneLink() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("C", carrierOf("00-" + TID + "-" + spanId(1) + "-01"));

        tracer.linkFrom("C", new MapCarrierAccess()).process(rec);

        assertEquals(TID + "-" + spanId(1), links());
    }

    @Test
    public void linkFromArrayAddsOneLinkPerElement() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("C", new Object[]{carrierOf("00-" + TID + "-" + spanId(1) + "-01"),
                carrierOf("00-" + TID + "-" + spanId(2) + "-01")});

        tracer.linkFrom("C", new MapCarrierAccess()).process(rec);

        assertEquals(TID + "-" + spanId(1) + " " + TID + "-" + spanId(2), links());
    }

    @Test
    public void linkFromIgnoresMissingFieldAndUnreadableCarriers() {
        Map<String, Object> rec = new HashMap<String, Object>();
        tracer.linkFrom("C", new MapCarrierAccess()).process(rec);

        rec.put("C", carrierOf("00-" + TID + "-" + spanId(1) + "-01"));
        tracer.linkFrom("C", new MapCarrierAccess(true, false)).process(rec); // get throws

        assertNull(links());
    }

    @Test
    public void linkFromKeepsTheLinksBeforeACollectionWhoseIterationFails() {
        final Map<String, String> first = carrierOf("00-" + TID + "-" + spanId(1) + "-01");
        List<Object> hostile = new ArrayList<Object>() {
            @Override
            public java.util.Iterator<Object> iterator() {
                return new java.util.Iterator<Object>() {
                    private boolean done;

                    @Override
                    public boolean hasNext() {
                        if (done) {
                            throw new IllegalStateException("iteration fails");
                        }
                        return true;
                    }

                    @Override
                    public Object next() {
                        done = true;
                        return first;
                    }
                };
            }
        };
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("C", hostile);

        assertSame(rec, tracer.linkFrom("C", new MapCarrierAccess()).process(rec));

        assertEquals(TID + "-" + spanId(1), links());
    }

    @Test
    public void linkFromSurvivesACollectionWhoseIteratorFails() {
        List<Object> hostile = new ArrayList<Object>() {
            @Override
            public java.util.Iterator<Object> iterator() {
                throw new IllegalStateException("iterator fails");
            }
        };
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("C", hostile);

        assertSame(rec, tracer.linkFrom("C", new MapCarrierAccess()).process(rec));

        assertNull(links());
    }

    @Test
    public void linkFromKeepsTheFirstLinkWhenNextFailsAfterOneElement() {
        final Map<String, String> first = carrierOf("00-" + TID + "-" + spanId(1) + "-01");
        List<Object> hostile = new ArrayList<Object>() {
            @Override
            public java.util.Iterator<Object> iterator() {
                return new java.util.Iterator<Object>() {
                    private boolean done;

                    @Override
                    public boolean hasNext() {
                        return true;
                    }

                    @Override
                    public Object next() {
                        if (done) {
                            throw new IllegalStateException("next fails");
                        }
                        done = true;
                        return first;
                    }
                };
            }
        };
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("C", hostile);

        assertSame(rec, tracer.linkFrom("C", new MapCarrierAccess()).process(rec));

        assertEquals(TID + "-" + spanId(1), links());
    }
}
