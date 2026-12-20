package com.jitlogic.zorka.instrument.libs.grpc;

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
 * Base of the {@code libs/grpc} tests that drive real instrumented calls through the fakes: an agent with the
 * Module, tracer and distributed tracing on and every trace kept, a capturing output and the loader of the fakes.
 */
public abstract class GrpcTestBase {

    protected static final String T = "0af7651916cd43dd8448eb211c80319c";
    protected static final String S = "b7ad6b7169203331";
    protected static final String SERVICE = "zorka.e2e.Echo";
    protected static final String METHOD = "Say";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Agent properties of the test; the base sets the Module, the tracer and zero minimum times. */
    protected InstrumentFixture.Builder fixture() {
        return InstrumentFixture.builder().modules("libs/grpc").tracer(true).dtrace(true)
            .prop("tracer.propagation", "w3c")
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
        app = new TransformingLoader(f.agent(), GrpcFixture.PREFIXES);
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
        return (Map<String, Object>) app.call(GrpcFixture.APP, scenario, args);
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
