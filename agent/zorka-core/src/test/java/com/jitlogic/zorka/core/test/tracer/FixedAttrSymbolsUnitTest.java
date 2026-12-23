package com.jitlogic.zorka.core.test.tracer;

import java.util.LinkedHashMap;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.ltracer.LTracerLib;
import com.jitlogic.zorka.core.spy.plugins.TraceBeginProcessor;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static org.junit.Assert.*;

/**
 * Names a Probe fixes when it is built (attribute names, a Trace Type without {@code ${...}}) are turned into symbol
 * ids then, not on every call. A tracer of its own on a registry that records the lookups.
 */
public class FixedAttrSymbolsUnitTest extends ZorkaFixture {

    /** Records the names looked up. */
    private static final class Lookups extends SymbolRegistry {
        private final List<String> names = new ArrayList<String>();

        @Override
        public int symbolId(String symbol) {
            names.add(symbol);
            return super.symbolId(symbol);
        }

        /** The id, without recording the lookup. */
        private int id(String symbol) {
            return super.symbolId(symbol);
        }
    }

    private final Lookups registry = new Lookups();
    private LTracer ltracer;
    private TracerLib lib;
    private LTraceHandler handler;

    @Before
    public void setUpTracer() {
        ltracer = new LTracer(agentInstance.getTracerMatcherSet(), registry, null);
        lib = new LTracerLib(registry, agentInstance.getMetricsRegistry(), ltracer, agentInstance.getConfig(), null);
        handler = ltracer.getLtHandler();
    }

    private static Map<String, Object> rec(Object... fields) {
        Map<String, Object> rec = new HashMap<String, Object>();
        for (int i = 0; i < fields.length; i += 2) {
            rec.put((String) fields[i], fields[i + 1]);
        }
        return rec;
    }

    private Object attr(String name) {
        return handler.realTop().getAttr(registry.id(name));
    }

    /** Runs the processor in a new frame that begins a Span. */
    private void inNewSpan(SpyProcessor p, Map<String, Object> rec) {
        handler.traceEnter(1, 1L);
        handler.traceBegin(registry.id("outer"), 1L, 0);
        p.process(rec);
    }

    @Test
    public void traceBeginWithFixedTraceTypeLooksNothingUpPerCall() {
        TraceBeginProcessor begin = new TraceBeginProcessor(ltracer, "http", 0, TraceMarker.THREAD_NAME_ATTR, registry);
        registry.names.clear();

        for (int i = 0; i < 2; i++) {
            handler.traceEnter(1, 1L);
            begin.process(rec());

            assertEquals(registry.id("http"), handler.realTop().getMarker().getTraceId());
            assertEquals("http", attr("component"));
            assertEquals("" + Thread.currentThread().getId(), attr("thread.id"));
            assertEquals(Thread.currentThread().getName(), attr("thread.name"));
        }
        assertEquals(Collections.emptyList(), registry.names);
    }

    @Test
    public void traceBeginWithTemplatedTraceTypeFollowsTheRecord() {
        TraceBeginProcessor begin = new TraceBeginProcessor(ltracer, "T_${KIND}", 0, 0, registry);

        for (String kind : new String[] { "a", "b" }) {
            handler.traceEnter(1, 1L);
            begin.process(rec("KIND", kind));

            assertEquals(registry.id("T_" + kind), handler.realTop().getMarker().getTraceId());
            assertEquals("T_" + kind, attr("component"));
        }
    }

    @Test
    public void distributedTracingProcessorsSetSpanKindWithoutLookingItUp() {
        SpyProcessor in = lib.dtraceInput(DFM_ZIPKIN, DFK_SERVER);
        SpyProcessor out = lib.dtraceOutput(0, DFK_CLIENT);
        SpyProcessor inject = lib.injectContext(DFK_PRODUCER, null, null);

        SpyProcessor[] processors = { in, out, inject };
        int[] kinds = { DFK_SERVER, DFK_CLIENT, DFK_PRODUCER };
        for (int i = 0; i < processors.length; i++) {
            registry.names.clear();
            handler.traceEnter(1, 1L);
            handler.traceBegin(registry.id("outer"), 1L, 0);
            processors[i].process(rec());

            assertEquals(SPAN_KINDS.get(kinds[i]), attr("span.kind"));
            assertEquals(Collections.emptyList(), registry.names);
        }
    }

    @Test
    public void asyncAttrAndAsyncGetLookNothingUpPerCall() {
        SpyProcessor set = lib.asyncAttr("KEY", "rpc.method", "V");
        SpyProcessor get = lib.asyncGet("KEY", "rpc.method", "M");
        Object key = new Object();
        ltracer.asyncBegin("t", key, 1);
        registry.names.clear();

        for (String value : new String[] { "Say", "Sing" }) {
            set.process(rec("KEY", key, "V", value));
            Map<String, Object> rec = rec("KEY", key);
            get.process(rec);
            assertEquals(value, rec.get("M"));
        }
        assertEquals(Collections.emptyList(), registry.names);
        assertEquals("Sing", lib.asyncSpanGet(key, "rpc.method"));
    }

    @Test
    public void asyncGetWithoutAnAttributeNameGivesNothing() {
        SpyProcessor set = lib.asyncAttr("KEY", null, "V");
        SpyProcessor get = lib.asyncGet("KEY", null, "M");
        Object key = new Object();
        ltracer.asyncBegin("t", key, 1);

        set.process(rec("KEY", key, "V", "x"));
        Map<String, Object> rec = rec("KEY", key);
        get.process(rec);

        assertFalse(rec.containsKey("M"));
    }

    @Test
    public void asyncSpansAndResumedWorkLookUpTheTraceTypeOnly() {
        Object key = new Object();
        TraceBeginProcessor begin = new TraceBeginProcessor(ltracer, "http", 0, 0, registry);
        handler.traceEnter(1, 1L);
        begin.process(rec());
        registry.names.clear();

        ltracer.asyncBeginFrom("t", key, 1, null, null, DFK_CONSUMER);
        ltracer.asyncInject(key, DFK_PRODUCER, null, null, DFM_ZIPKIN);

        assertEquals(Arrays.asList("t"), registry.names);
        assertEquals("t", lib.asyncSpanGet(key, "component"));
        assertEquals(SPAN_KINDS.get(DFK_PRODUCER), lib.asyncSpanGet(key, "span.kind"));

        Object work = new Object();
        ltracer.handOff(work);
        final LTraceHandler[] other = new LTraceHandler[1];
        final Object[] attrs = new Object[2];
        registry.names.clear();
        Thread t = new Thread(() -> {
            other[0] = ltracer.getLtHandler();
            other[0].traceEnter(2, 2L);
            ltracer.resume(work, "resumed");
            attrs[0] = other[0].realTop().getAttr(registry.id("component"));
            attrs[1] = other[0].realTop().getAttr(registry.id("thread.id"));
        });
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }

        assertEquals(Arrays.asList("resumed"), registry.names);
        assertEquals("resumed", attrs[0]);
        assertEquals("" + t.getId(), attrs[1]);
    }

    @Test
    public void asyncSpanBeginLooksTheMethodOfItsContextUpOnce() {
        final List<TraceRecord> out = new ArrayList<TraceRecord>();
        ltracer.addOutput(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord item) {
                return out.add((TraceRecord) item);
            }
        });
        long minTraceTime = TraceMarker.getMinTraceTime();
        TraceMarker.setMinTraceTime(0);
        try {
            SpyContext ctx = new SpyContext(SpyDefinition.instance("s"), "com.acme.Client", "send", "()V", 1);
            Object first = new Object(), second = new Object();
            lib.asyncSpanBegin("t", first, ctx);
            registry.names.clear();

            lib.asyncSpanBegin("t", second, ctx);

            assertEquals("only the Trace Type is looked up", Arrays.asList("t"), registry.names);
            lib.asyncSpanEnd(first, null);
            lib.asyncSpanEnd(second, null);
            assertEquals(2, out.size());
            for (TraceRecord span : out) {
                assertEquals("com.acme.Client", registry.symbolName(span.getClassId()));
                assertEquals("send", registry.symbolName(span.getMethodId()));
                assertEquals("()V", registry.symbolName(span.getSignatureId()));
            }
        } finally {
            TraceMarker.setMinTraceTime(minTraceTime);
        }
    }

    /** Runs the processor in a new frame and returns the names it looked up. */
    private List<String> lookupsInNewFrame(SpyProcessor p, Map<String, Object> rec) {
        handler.traceEnter(1, 1L);
        registry.names.clear();
        p.process(rec);
        return new ArrayList<String>(registry.names);
    }

    @Test
    public void procAttrLooksTheAttributeOfAMapKeyUpOnce() {
        Map<Object, Object> headers = new LinkedHashMap<Object, Object>();
        headers.put("a", Collections.singletonList("1"));
        headers.put("b", Collections.singletonList("2"));
        SpyProcessor any = lib.procAttr(TracerLib.PA_MAP_OF_ANY | TracerLib.PA_TO_STRING, "any.", "M");
        SpyProcessor first = lib.procAttr(TracerLib.PA_MAP_OF_LISTS_1, "first.", "M");

        lookupsInNewFrame(any, rec("M", headers));
        assertEquals(Collections.emptyList(), lookupsInNewFrame(any, rec("M", headers)));
        assertEquals("[1]", attr("any.a"));
        assertEquals("[2]", attr("any.b"));

        lookupsInNewFrame(first, rec("M", headers));
        assertEquals(Collections.emptyList(), lookupsInNewFrame(first, rec("M", headers)));
        assertEquals("1", attr("first.a"));
        assertEquals("2", attr("first.b"));
    }

    @Test
    public void procAttrKeepsABoundedNumberOfMapKeyAttributes() {
        Map<Object, Object> headers = new LinkedHashMap<Object, Object>();
        for (int i = 0; i < 1500; i++) {
            headers.put("k" + i, i);
        }
        headers.put(7, "not a text key");
        SpyProcessor p = lib.procAttr(TracerLib.PA_MAP_OF_ANY, "h.", "M");

        assertEquals(1501, lookupsInNewFrame(p, rec("M", headers)).size());
        List<String> again = lookupsInNewFrame(p, rec("M", headers));

        assertEquals("the keys past 1024 and the key that is no text", 1500 - 1024 + 1, again.size());
        assertEquals("h.k1024", again.get(0));
        assertEquals(0, attr("h.k0"));
        assertEquals(1499, attr("h.k1499"));
        assertEquals("not a text key", attr("h.7"));
    }
}
