package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.output.DTraceFormatterZJ;
import com.jitlogic.zorka.core.spy.output.DTraceOutput;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.common.util.ObjectInspector.get;
import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** {@code asyncBeginFrom} with a span kind: messaging consumers are {@code consumer}, not {@code server}. */
public class AsyncSpanBeginFromKindUnitTest extends AsyncSpanTestBase {

    private static final String T = "0af7651916cd43dd8448eb211c80319c";
    private static final String S = "b7ad6b7169203331";

    @Before
    public void setUpInbound() throws Exception {
        TraceMarker.setMinTraceTime(0);
        spy.add(spy.instance("inbound").onEnter(spy.fetchArg("KEY", 1), spy.fetchArg("C", 2),
                tracer.asyncBeginFrom("receive", "KEY", "C", new MapCarrierAccess(), DFK_CONSUMER))
                .include(spy.byMethod(FIX, "inbound")));
        fx = instantiate(agentInstance.getClassTransformer(), FIX);
    }

    private static Map<String, String> carrier(String... nameValue) {
        Map<String, String> h = new HashMap<String, String>();
        for (int i = 0; i < nameValue.length; i += 2) h.put(nameValue[i], nameValue[i + 1]);
        return h;
    }

    private TraceRecord inboundSpan(Map<String, String> carrier) throws Exception {
        out.clear();
        Object key = new Object();
        invoke(fx, "inbound", key, carrier);
        tracer.asyncSpanEnd(key, null);
        assertEquals(1, out.size());
        return out.get(0);
    }

    private void assertConsumerContinues(Map<String, String> carrier) throws Exception {
        TraceRecord span = inboundSpan(carrier);
        DTraceContext sc = span.getMarker().getDstate();

        assertEquals(T, sc.getTraceIdHex());
        assertEquals(S, sc.getParentIdHex());
        assertTrue(sc.getSpanId() != 0);
        assertEquals("CONSUMER", span.getAttr(sid("span.kind")));
        assertEquals(DFK_CONSUMER, sc.getFlags() & DFK_MASK);
        assertEquals("receive", name(span.getTraceId()));
    }

    @Test
    public void traceparentGivesAConsumerContinuingTheRemoteContext() throws Exception {
        assertConsumerContinues(carrier("traceparent", "00-" + T + "-" + S + "-01"));
    }

    @Test
    public void b3GivesAConsumerContinuingTheRemoteContext() throws Exception {
        assertConsumerContinues(carrier("b3", T + "-" + S + "-1"));
    }

    @Test
    public void multiB3GivesAConsumerContinuingTheRemoteContext() throws Exception {
        assertConsumerContinues(carrier("x-b3-traceid", T, "x-b3-spanid", S, "x-b3-sampled", "1"));
    }

    @Test
    public void uberTraceIdGivesAConsumerContinuingTheRemoteContext() throws Exception {
        assertConsumerContinues(carrier("uber-trace-id", T + ":" + S + ":0000000000000000:01"));
    }

    @Test
    public void directFormTakesTheKindToo() {
        Object key = new Object();
        tracer.asyncSpanBeginFrom("receive", key, carrier("traceparent", "00-" + T + "-" + S + "-01"),
                new MapCarrierAccess(), DFK_CONSUMER);
        tracer.asyncSpanEnd(key, null);

        assertEquals(1, out.size());
        assertEquals("CONSUMER", out.get(0).getAttr(sid("span.kind")));
        assertEquals(DFK_CONSUMER, out.get(0).getMarker().getDstate().getFlags() & DFK_MASK);
    }

    @Test
    public void aCarrierWithoutContextGivesAConsumerOfANewTrace() throws Exception {
        TraceRecord span = inboundSpan(carrier("accept", "*/*"));

        assertEquals(0, span.getMarker().getDstate().getParentId());
        assertEquals("CONSUMER", span.getAttr(sid("span.kind")));
        assertEquals(DFK_CONSUMER, span.getMarker().getDstate().getFlags() & DFK_MASK);
    }

    @Test
    public void zipkinOutputShowsTheConsumerKind() throws Exception {
        TraceRecord span = inboundSpan(carrier("traceparent", "00-" + T + "-" + S + "-01"));
        final List<PerfTextChunk> results = new ArrayList<PerfTextChunk>();
        DTraceOutput zipkin = new DTraceOutput(new DTraceFormatterZJ(config, symbols, TracerLib.OPENTRACING_TAGS),
                new ZorkaSubmitter<PerfTextChunk>() {
                    @Override
                    public boolean submit(PerfTextChunk item) {
                        return results.add(item);
                    }
                });

        zipkin.submit(span);

        assertEquals(1, results.size());
        Object json = new JSONReader().read(new String(results.get(0).getData()));
        assertEquals("CONSUMER", get(json, "0", "kind"));
        assertEquals(S, get(json, "0", "parentId"));
    }

    @Test
    public void insideASpanItIsAChildWithTheCarrierContextAsLinkAndTheKind() throws Exception {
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
        DTraceContext pc = parent.getMarker().getDstate(), sc = span.getMarker().getDstate();
        assertEquals(pc.getTraceIdHex(), sc.getTraceIdHex());
        assertEquals(pc.getSpanId(), sc.getParentId());
        assertEquals(T + "-" + S, span.getAttr(sid("zorka.links")));
        assertEquals("CONSUMER", span.getAttr(sid("span.kind")));
        assertEquals(DFK_CONSUMER, sc.getFlags() & DFK_MASK);
    }

    @Test
    public void theFourArgumentFormStillGivesServer() throws Exception {
        Object key = new Object();
        tracer.asyncSpanBeginFrom("server", key, carrier("traceparent", "00-" + T + "-" + S + "-01"),
                new MapCarrierAccess());
        tracer.asyncSpanEnd(key, null);

        TraceRecord span = out.get(out.size() - 1);
        assertEquals("SERVER", span.getAttr(sid("span.kind")));
        assertEquals(DFK_SERVER, span.getMarker().getDstate().getFlags() & DFK_MASK);
    }
}
