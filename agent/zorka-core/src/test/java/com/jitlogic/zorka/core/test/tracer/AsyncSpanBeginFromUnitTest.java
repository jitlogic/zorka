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

import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** {@code asyncBeginFrom}: Async Spans that continue the trace context of an inbound carrier. */
public class AsyncSpanBeginFromUnitTest extends AsyncSpanTestBase {

    private static final String T = "0af7651916cd43dd8448eb211c80319c";
    private static final String S = "b7ad6b7169203331";

    @Before
    public void setUpInbound() throws Exception {
        TraceMarker.setMinTraceTime(0);
        spy.add(spy.instance("inbound").onEnter(spy.fetchArg("KEY", 1), spy.fetchArg("C", 2),
                tracer.asyncBeginFrom("server", "KEY", "C", new MapCarrierAccess()))
                .include(spy.byMethod(FIX, "inbound")));
        fx = instantiate(agentInstance.getClassTransformer(), FIX);
    }

    private static Map<String, String> carrier(String... nameValue) {
        Map<String, String> h = new HashMap<String, String>();
        for (int i = 0; i < nameValue.length; i += 2) h.put(nameValue[i], nameValue[i + 1]);
        return h;
    }

    private TraceRecord inboundSpan(Map<String, String> carrier) throws Exception {
        Object key = new Object();
        invoke(fx, "inbound", key, carrier);
        tracer.asyncSpanEnd(key, null);
        assertEquals(1, out.size());
        return out.get(0);
    }

    private static void assertContinues(TraceRecord span, String traceId, String parentId) {
        DTraceContext sc = span.getMarker().getDstate();
        assertEquals(traceId, sc.getTraceIdHex());
        assertEquals(parentId, sc.getParentIdHex());
        assertTrue(sc.getSpanId() != 0);
        assertNotEquals(parentId, sc.getSpanIdHex());
    }

    @Test
    public void traceparentInNoSpanGivesARootSpanContinuingTheRemoteContext() throws Exception {
        TraceRecord span = inboundSpan(carrier("traceparent", "00-" + T + "-" + S + "-01", "tracestate", "k=v"));

        assertContinues(span, T, S);
        assertEquals("SERVER", span.getAttr(sid("span.kind")));
        assertEquals("server", name(span.getTraceId()));
        assertEquals("inbound", name(span.getMethodId()));
        DTraceContext sc = span.getMarker().getDstate();
        assertEquals(DFM_W3C, sc.getFlags() & DFM_MASK);
        assertEquals(DFK_SERVER, sc.getFlags() & DFK_MASK);
        assertEquals("k=v", sc.getTraceState());
    }

    @Test
    public void b3InNoSpanGivesARootSpanContinuingTheRemoteContext() throws Exception {
        TraceRecord span = inboundSpan(carrier("b3", T + "-" + S + "-1"));
        assertContinues(span, T, S);
        assertEquals("SERVER", span.getAttr(sid("span.kind")));
    }

    @Test
    public void multiB3InNoSpanGivesARootSpanContinuingTheRemoteContext() throws Exception {
        assertContinues(inboundSpan(carrier("x-b3-traceid", T, "x-b3-spanid", S, "x-b3-sampled", "1")), T, S);
    }

    @Test
    public void uberTraceIdWithTheDirectFormGivesARootSpanContinuingTheRemoteContext() {
        Object key = new Object();
        tracer.asyncSpanBeginFrom("server", key, carrier("uber-trace-id", T + ":" + S + ":0000000000000000:01"),
                new MapCarrierAccess());
        tracer.asyncSpanEnd(key, null);

        assertEquals(1, out.size());
        assertContinues(out.get(0), T, S);
        assertEquals("SERVER", out.get(0).getAttr(sid("span.kind")));
    }

    @Test
    public void traceTypeTemplatesAreFilledFromTheRecord() {
        Object job = new Object(), request = new Object();

        tracer.asyncBegin("job-${KIND}", "KEY")
                .process(ZorkaUtil.<String, Object>map("KEY", job, "KIND", "mail"));
        tracer.asyncBeginFrom("server ${PATH:/}", "KEY", "C", new MapCarrierAccess())
                .process(ZorkaUtil.<String, Object>map("KEY", request));
        tracer.asyncSpanEnd(job, null);
        tracer.asyncSpanEnd(request, null);

        assertEquals(2, out.size());
        assertEquals("job-mail", name(out.get(0).getTraceId()));
        assertEquals("server /", name(out.get(1).getTraceId()));
    }

    @Test
    public void noContextNullCarrierAndDropContextGiveANewTrace() throws Exception {
        for (Map<String, String> c : new Map[]{carrier("accept", "*/*"), null, carrier("b3", "0")}) {
            out.clear();
            TraceRecord span = inboundSpan(c);
            DTraceContext sc = span.getMarker().getDstate();
            assertEquals(0, sc.getParentId());
            assertTrue(sc.getTraceId1() != 0 && sc.getSpanId() != 0);
            assertEquals("SERVER", span.getAttr(sid("span.kind")));
        }
    }

    @Test
    public void throwingCarrierGivesANewTraceAndNoException() throws Exception {
        Object key = new Object();
        tracer.asyncSpanBeginFrom("server", key, carrier("traceparent", "00-" + T + "-" + S + "-01"),
                new MapCarrierAccess(true, true));
        tracer.asyncSpanEnd(key, null);

        DTraceContext sc = out.get(0).getMarker().getDstate();
        assertEquals(0, sc.getParentId());
        assertNotEquals(T, sc.getTraceIdHex());
    }

    @Test
    public void insideASpanItIsAChildOfThatSpanWithTheCarrierContextAsOneLink() throws Exception {
        final Object key = new Object();
        invoke(fx, "inSpanKept", new Object(), (Runnable) () -> {
            try {
                invoke(fx, "inbound", key, carrier("traceparent", "00-" + T + "-" + S + "-01"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        tracer.asyncSpanEnd(key, null);

        TraceRecord parent = out.get(0), span = out.get(out.size() - 1);
        assertEquals("server", name(span.getTraceId()));
        DTraceContext pc = parent.getMarker().getDstate(), sc = span.getMarker().getDstate();
        assertEquals(pc.getTraceIdHex(), sc.getTraceIdHex());
        assertEquals(pc.getSpanId(), sc.getParentId());
        assertEquals(T + "-" + S, span.getAttr(sid("zorka.links")));
        assertEquals("SERVER", span.getAttr(sid("span.kind")));
    }
}
