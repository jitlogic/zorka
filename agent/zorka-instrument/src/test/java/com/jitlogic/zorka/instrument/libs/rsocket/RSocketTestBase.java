package com.jitlogic.zorka.instrument.libs.rsocket;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;
import org.junit.Before;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Base of the {@code libs/rsocket} tests that drive real instrumented calls through the fakes: an agent with the
 * Module, tracer and distributed tracing on and every trace kept, a capturing output and the loader of the fakes.
 */
public abstract class RSocketTestBase {

    protected static final String T = "0af7651916cd43dd8448eb211c80319c";
    protected static final String S = "b7ad6b7169203331";
    protected static final String P = "00f067aa0ba902b7";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** {@code tracer.propagation} of the agent. */
    protected String propagation = "zipkin";

    /** Agent properties of the test; the base sets the Module, the tracer and zero minimum times. */
    protected InstrumentFixture.Builder fixture() {
        return InstrumentFixture.builder().modules("libs/rsocket").tracer(true).dtrace(true)
            .prop("tracer.propagation", propagation)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
    }

    @Before
    public void startAgent() {
        f = fixture().start();
        f.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        });
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), RSocketFixture.PREFIXES);
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> run(String scenario, Object... args) {
        return (Map<String, Object>) app.call(RSocketFixture.APP, scenario, args);
    }

    protected Map<String, Object> request(String interaction, String route, String data, Map<String, Object> entries,
                                          String mode, String outcome) {
        return run("request", interaction, route, data, entries, mode, outcome);
    }

    protected Map<String, Object> respond(String interaction, byte[] metadata, String data, String then,
                                          boolean interceptor) {
        return run("respond", interaction, metadata, data, then, interceptor);
    }

    /** Composite metadata: a route and entries (mime type to content). */
    protected byte[] composite(String route, Map<String, byte[]> entries) {
        return (byte[]) app.call(RSocketFixture.APP, "composite", route, entries);
    }

    /** Composite metadata with a route and a Zipkin tracing entry (sampled; 128-bit trace id, parent). */
    protected byte[] zipkinMetadata(String route, String traceId, String spanId, String parentId) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(33);
        b.put((byte) (0x80 | 0x20 | 0x08 | (parentId != null ? 0x04 : 0)));
        b.putLong(Long.parseUnsignedLong(traceId.substring(0, 16), 16));
        b.putLong(Long.parseUnsignedLong(traceId.substring(16), 16));
        b.putLong(Long.parseUnsignedLong(spanId, 16));
        if (parentId != null) {
            b.putLong(Long.parseUnsignedLong(parentId, 16));
        }
        return composite(route, java.util.Collections.singletonMap("message/x.rsocket.tracing-zipkin.v0",
            java.util.Arrays.copyOf(b.array(), b.position())));
    }

    /** The contents of the entries of composite metadata with well-known id {@code id}, in order. */
    protected static List<byte[]> entries(byte[] md, int id) {
        List<byte[]> ret = new ArrayList<byte[]>();
        int p = 0;
        while (md != null && p < md.length) {
            int first = md[p++] & 0xff;
            int found = (first & 0x80) != 0 ? first & 0x7f : -1;
            if (found < 0) {
                p += first + 1;
            }
            int len = ((md[p] & 0xff) << 16) | ((md[p + 1] & 0xff) << 8) | (md[p + 2] & 0xff);
            p += 3;
            if (found == id) {
                ret.add(java.util.Arrays.copyOfRange(md, p, p + len));
            }
            p += len;
        }
        return ret;
    }

    /** A sampled Zipkin tracing entry with a 128-bit trace id. */
    protected static byte[] zipkinEntry(String traceId, String spanId) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(25);
        b.put((byte) (0x80 | 0x20 | 0x08));
        b.putLong(Long.parseUnsignedLong(traceId.substring(0, 16), 16));
        b.putLong(Long.parseUnsignedLong(traceId.substring(16), 16));
        b.putLong(Long.parseUnsignedLong(spanId, 16));
        return b.array();
    }

    /** Trace id (hex, 16 or 32 digits) and span id of a Zipkin tracing entry. */
    protected static String[] zipkinIds(byte[] z) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(z);
        int flags = b.get() & 0xff;
        String tid = (flags & 0x08) != 0 ? String.format("%016x%016x", b.getLong(), b.getLong())
            : String.format("%016x", b.getLong());
        return new String[]{tid, String.format("%016x", b.getLong())};
    }

    @SuppressWarnings("unchecked")
    protected static byte[] sentMetadata(Map<String, Object> r) {
        return ((List<byte[]>) r.get("metadata")).get(0);
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /** Async Spans of the Module: records with {@code rpc.system}, in emission order. */
    protected List<TraceRecord> rpcSpans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (attr(r, "rpc.system") != null) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord onlyRpcSpan() {
        List<TraceRecord> spans = rpcSpans();
        if (spans.size() != 1) {
            throw new AssertionError("expected one rpc Async Span, got " + describe(spans));
        }
        return spans.get(0);
    }

    /** Spans whose parent is the given Span (resumed children). */
    protected List<TraceRecord> childrenOf(TraceRecord parent) {
        long spanId = ctx(parent).getSpanId();
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (r != parent && r.getMarker() != null && r.getMarker().getDstate() != null
                    && ctx(r).getParentId() == spanId) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** True when a method of the given name is in the record's Call Tree. */
    protected boolean callTreeHas(TraceRecord r, String method) {
        if (method.equals(name(r.getMethodId()))) {
            return true;
        }
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                if (callTreeHas(c, method)) {
                    return true;
                }
            }
        }
        return false;
    }

    protected long zabbix(String key) {
        return ((Number) f.zabbix(key)).longValue();
    }

    protected String describe(List<TraceRecord> recs) {
        StringBuilder sb = new StringBuilder("[");
        for (TraceRecord r : recs) {
            sb.append(r.getMarker() != null ? name(r.getMarker().getTraceId()) : "-").append(':')
                .append(name(r.getClassId())).append('.').append(name(r.getMethodId())).append(' ');
            if (r.getAttrs() != null) {
                for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                    sb.append(name(e.getKey())).append('=').append(e.getValue()).append(' ');
                }
            }
            sb.append("; ");
        }
        return sb.append(']').toString();
    }
}
