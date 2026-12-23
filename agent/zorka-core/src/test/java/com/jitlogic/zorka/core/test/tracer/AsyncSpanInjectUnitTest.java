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

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static org.junit.Assert.*;

/** {@code asyncInject}: the open Async Span's own context written into an outbound carrier. */
public class AsyncSpanInjectUnitTest extends AsyncSpanTestBase {

    private static final String T = "0af7651916cd43dd8448eb211c80319c";
    private static final String S = "b7ad6b7169203331";
    private static final String EXISTING = "00-11111111111111111111111111111111-2222222222222222-01";

    public AsyncSpanInjectUnitTest() {
        configProperties.setProperty("tracer.propagation", "w3c");
    }

    @Before
    public void setUpInject() {
        TraceMarker.setMinTraceTime(0);
    }

    private static Map<String, String> carrier(String... nameValue) {
        Map<String, String> h = new HashMap<String, String>();
        for (int i = 0; i < nameValue.length; i += 2) h.put(nameValue[i], nameValue[i + 1]);
        return h;
    }

    /** Begins an Async Span that continues an inbound context: its context has the inbound propagation mode. */
    private Object spanFrom(String... inbound) {
        Object key = new Object();
        tracer.asyncSpanBeginFrom("server", key, carrier(inbound), new MapCarrierAccess());
        return key;
    }

    private Map<String, Object> rec(Object key, Map<String, String> carrier) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);
        rec.put("C", carrier);
        return rec;
    }

    private DTraceContext end(Object key) {
        tracer.asyncSpanEnd(key, null);
        return out.get(out.size() - 1).getMarker().getDstate();
    }

    @Test
    public void w3cSpanWritesItsOwnTraceAndSpanIdAsTraceparent() {
        Object key = spanFrom("traceparent", "00-" + T + "-" + S + "-01", "tracestate", "k=v");
        Map<String, String> c = carrier();

        tracer.asyncInject("KEY", DFK_CLIENT, "C", new MapCarrierAccess()).process(rec(key, c));
        DTraceContext sc = end(key);

        assertEquals("00-" + T + "-" + sc.getSpanIdHex() + "-01", c.get("traceparent"));
        assertEquals("k=v", c.get("tracestate"));
        assertEquals("CLIENT", out.get(0).getAttr(sid("span.kind")));
    }

    @Test
    public void singleB3SpanWritesItsOwnIdsWithItsParent() {
        Object key = spanFrom("b3", T + "-" + S + "-1");
        Map<String, String> c = carrier();

        tracer.asyncSpanInject(key, DFK_CLIENT, c, new MapCarrierAccess());
        DTraceContext sc = end(key);

        assertEquals(T + "-" + sc.getSpanIdHex() + "-1-" + S, c.get("b3"));
        assertNull(c.get("x-b3-traceid"));
    }

    @Test
    public void multiB3SpanWritesItsOwnIds() {
        Object key = spanFrom("x-b3-traceid", T, "x-b3-spanid", S, "x-b3-sampled", "1");
        Map<String, String> c = carrier();

        tracer.asyncSpanInject(key, DFK_PRODUCER, c, new MapCarrierAccess());
        DTraceContext sc = end(key);

        assertEquals(T, c.get("x-b3-traceid"));
        assertEquals(sc.getSpanIdHex(), c.get("x-b3-spanid"));
        assertEquals(S, c.get("x-b3-parentspanid"));
        assertEquals("1", c.get("x-b3-sampled"));
        assertEquals("PRODUCER", out.get(0).getAttr(sid("span.kind")));
    }

    @Test
    public void jaegerSpanWritesItsOwnIdsAndBaggage() {
        Map<String, String> inbound = carrier("uber-trace-id", T + ":" + S + ":0000000000000000:01");
        Object key = new Object();
        tracer.asyncSpanBeginFrom("server", key, inbound, new MapCarrierAccess());
        Map<String, String> c = carrier();

        tracer.asyncSpanInject(key, DFK_CLIENT, c, new MapCarrierAccess());
        DTraceContext sc = end(key);

        assertEquals(T + ":" + sc.getSpanIdHex() + ":" + S + ":01", c.get("uber-trace-id"));
    }

    @Test
    public void spanWithoutAPropagationModeUsesTracerPropagation() {
        Object key = new Object();
        tracer.asyncSpanBegin("t", key);
        Map<String, String> c = carrier();

        tracer.asyncSpanInject(key, DFK_CLIENT, c, new MapCarrierAccess());
        DTraceContext sc = end(key);

        assertEquals("00-" + sc.getTraceIdHex() + "-" + sc.getSpanIdHex() + "-01", c.get("traceparent"));
    }

    @Test
    public void spanBegunInADroppedTraceWritesNothing() {
        LTraceHandler th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        th.traceEnter(40, 40L);
        th.traceBegin(sid("HTTP"), 40L, 0);
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER).process(new HashMap<String, Object>(carrier("b3", "0")));
        assertTrue("inbound trace dropped", th.getDTraceState().hasFlags(F_DROP));
        Object key = new Object();
        tracer.asyncSpanBegin("http", key);
        Map<String, String> c = carrier();

        tracer.asyncSpanInject(key, DFK_CLIENT, c, new MapCarrierAccess());

        assertTrue("wrote headers in a dropped trace: " + c, c.isEmpty());
    }

    @Test
    public void spanBegunInADroppedTraceWithAnAddedModeWritesNothing() {
        LTraceHandler th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        th.traceEnter(40, 40L);
        th.traceBegin(sid("HTTP"), 40L, 0);
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER | DFM_W3C).process(new HashMap<String, Object>(carrier("b3", "0")));
        assertTrue("inbound trace dropped", th.getDTraceState().hasFlags(F_DROP));
        Object key = new Object();
        tracer.asyncSpanBegin("http", key);
        Map<String, String> c = carrier();

        tracer.asyncSpanInject(key, DFK_CLIENT, c, new MapCarrierAccess());

        assertTrue("wrote headers in a dropped trace: " + c, c.isEmpty());
    }

    @Test
    public void existingTraceparentIsKeptAndBecomesALinkOfTheSpanInEveryMode() {
        String[][] inbound = {
                {"traceparent", "00-" + T + "-" + S + "-01"},
                {"b3", T + "-" + S + "-1"},
                {"x-b3-traceid", T, "x-b3-spanid", S},
                {"uber-trace-id", T + ":" + S + ":0000000000000000:01"},
                {"accept", "*/*"}, // no mode: tracer.propagation
        };
        for (String[] in : inbound) {
            out.clear();
            Object key = spanFrom(in);
            Map<String, String> c = carrier("traceparent", EXISTING);

            tracer.asyncInject("KEY", DFK_CLIENT, "C", new MapCarrierAccess()).process(rec(key, c));
            end(key);

            assertEquals(in[0], carrier("traceparent", EXISTING), c);
            assertEquals(in[0], "11111111111111111111111111111111-2222222222222222",
                    out.get(0).getAttr(sid("zorka.links")));
        }
    }

    @Test
    public void readOnlyCarrierIsSkippedWithoutException() {
        Object key = spanFrom("traceparent", "00-" + T + "-" + S + "-01");
        Map<String, String> c = carrier();
        Map<String, Object> rec = rec(key, c);

        assertSame(rec, tracer.asyncInject("KEY", DFK_CLIENT, "C", new MapCarrierAccess(false, true)).process(rec));
        end(key);

        assertTrue(c.isEmpty());
        assertEquals(1, out.size());
    }

    @Test
    public void withoutAnOpenAsyncSpanNothingIsWritten() {
        Map<String, String> c = carrier();
        tracer.asyncInject("KEY", DFK_CLIENT, "C", new MapCarrierAccess()).process(rec(new Object(), c));
        tracer.asyncSpanInject(new Object(), DFK_CLIENT, c, new MapCarrierAccess());
        tracer.asyncSpanInject(null, DFK_CLIENT, c, new MapCarrierAccess());

        assertTrue(c.isEmpty());
        assertEquals(0, out.size());
    }

    @Test
    public void injectedIdsEqualTheEmittedSpansIds() {
        Object key = new Object();
        tracer.asyncSpanBegin("t", key);
        Map<String, String> c = carrier();
        tracer.asyncSpanInject(key, DFK_CLIENT, c, new MapCarrierAccess());
        TraceRecord span;
        end(key);
        span = out.get(0);

        String tp = c.get("traceparent");
        assertNotNull(tp);
        String[] parts = tp.split("-");
        assertEquals(span.getMarker().getDstate().getTraceIdHex(), parts[1]);
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), parts[2]);
    }
}
