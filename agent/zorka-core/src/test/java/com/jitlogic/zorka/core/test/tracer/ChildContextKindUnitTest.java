package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.output.DTraceFormatterZJ;
import com.jitlogic.zorka.core.spy.output.DTraceOutput;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.common.util.ObjectInspector.get;
import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The context of a Span nested in another Span: its kind is the one the processor gives, not the parent's kind ORed
 * with it; without a kind the parent's kind stays.
 */
public class ChildContextKindUnitTest extends ZorkaFixture {

    private LTraceHandler th;
    private DTraceContext server;

    @Before
    public void serverSpan() {
        th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        th.traceEnter(1, 10L);
        th.traceBegin(sid("HTTP"), 10L, 0);
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER).process(new HashMap<String, Object>());
        server = th.getDTraceState();
    }

    /** Opens a Span inside the server Span, runs the processor there and returns the context it made. */
    private DTraceContext nested(SpyProcessor p) {
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        Map<String, Object> rec = new HashMap<String, Object>();
        p.process(rec);
        return (DTraceContext) rec.get(DTRACE);
    }

    private void assertParentUntouched() {
        assertEquals(DFK_SERVER, server.getFlags() & DFK_MASK);
    }

    @Test
    public void nestedInjectContextClientIsClient() {
        DTraceContext child = nested(tracer.injectContext(DFK_CLIENT, null, null));

        assertEquals(DFK_CLIENT, child.getFlags() & DFK_MASK);
        assertEquals(DFM_ZIPKIN, child.getFlags() & DFM_MASK);
        assertParentUntouched();
    }

    @Test
    public void nestedDtraceOutputClientIsClient() {
        DTraceContext child = nested(tracer.dtraceOutput(0, DFK_CLIENT));

        assertEquals(DFK_CLIENT, child.getFlags() & DFK_MASK);
        assertEquals(DFM_ZIPKIN, child.getFlags() & DFM_MASK);
        assertParentUntouched();
    }

    @Test
    public void nestedProducerIsProducer() {
        DTraceContext child = nested(tracer.injectContext(DFK_PRODUCER, null, null));

        assertEquals(DFK_PRODUCER, child.getFlags() & DFK_MASK);
        assertParentUntouched();
    }

    @Test
    public void nestedSpanWithoutKindKeepsParentKind() {
        assertEquals(DFK_SERVER, nested(tracer.dtraceOutput(0, 0)).getFlags() & DFK_MASK);
        assertEquals(DFK_SERVER, nested(tracer.injectContext(0, null, null)).getFlags() & DFK_MASK);
        assertParentUntouched();
    }

    @Test
    public void nestedDtraceInputConsumerIsConsumer() {
        DTraceContext child = nested(tracer.dtraceInput(DFM_ZIPKIN, DFK_CONSUMER));

        assertEquals(DFK_CONSUMER, child.getFlags() & DFK_MASK);
        assertEquals(DFM_ZIPKIN, child.getFlags() & DFM_MASK);
        assertParentUntouched();
    }

    @Test
    public void nestedDtraceInputWithoutKindKeepsParentKind() {
        assertEquals(DFK_SERVER, nested(tracer.dtraceInput(DFM_ZIPKIN, 0)).getFlags() & DFK_MASK);
        assertParentUntouched();
    }

    @Test
    public void nestedComponentIsInternal() throws Exception {
        DTraceContext child = nested(tracer.injectContext(DFK_COMPONENT, null, null));

        assertEquals(DFK_COMPONENT, child.getFlags() & DFK_MASK);
        assertEquals("COMPONENT", th.realTop().getAttr(sid("span.kind")));
        assertNull("no Zipkin kind: neither a request nor a call", get(zipkinOf(child), "0", "kind"));
        assertParentUntouched();
    }

    // ---- Zipkin output of the nested Span ---------------------------------------------------------------

    private final List<PerfTextChunk> chunks = new ArrayList<PerfTextChunk>();

    private final ZorkaSubmitter<PerfTextChunk> sink = new ZorkaSubmitter<PerfTextChunk>() {
        @Override
        public boolean submit(PerfTextChunk item) {
            chunks.add(item);
            return true;
        }
    };

    private Object zipkinOf(DTraceContext child) throws Exception {
        new DTraceOutput(new DTraceFormatterZJ(config, symbols, TracerLib.OPENTRACING_TAGS), sink).submit(th.realTop());
        assertEquals(1, chunks.size());
        Object json = new JSONReader().read(new String(chunks.get(0).getData()));
        assertEquals(child.getSpanIdHex(), get(json, "0", "id"));
        return json;
    }

    @Test
    public void zipkinShowsNestedClientAsClient() throws Exception {
        DTraceContext child = nested(tracer.injectContext(DFK_CLIENT, null, null));

        assertEquals("CLIENT", get(zipkinOf(child), "0", "kind"));
    }

    @Test
    public void zipkinShowsNestedSpanWithoutKindAsServer() throws Exception {
        DTraceContext child = nested(tracer.dtraceOutput(0, 0));

        assertEquals("SERVER", get(zipkinOf(child), "0", "kind"));
    }

    @Test
    public void zipkinShowsNestedDtraceInputConsumerAsConsumer() throws Exception {
        DTraceContext child = nested(tracer.dtraceInput(DFM_ZIPKIN, DFK_CONSUMER));

        assertEquals("CONSUMER", get(zipkinOf(child), "0", "kind"));
    }
}
