package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Base of the {@code messaging/pulsar} tests that drive real instrumented calls through the fakes: an agent with the
 * Module, tracer and distributed tracing on (unless a test says otherwise) and every trace kept, a capturing output
 * and the loader of the fakes. Each test starts the agent with {@link #start}.
 */
public abstract class PulsarTestBase {

    protected static final String T = "0af7651916cd43dd8448eb211c80319c";
    protected static final String S = "b7ad6b7169203331";
    protected static final String TOPIC = PulsarFixture.TOPIC;

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private long spyErrors;

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("messaging/pulsar").tracer(true).dtrace(true)
            .prop("tracer.propagation", "w3c")
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        f.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return !(obj instanceof TraceRecord) || out.add((TraceRecord) obj);
            }
        });
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PulsarFixture.PREFIXES);
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> run(String scenario, Map<String, Object> opts) {
        return (Map<String, Object>) app.call(PulsarFixture.APP, scenario, opts);
    }

    protected Object call(String scenario, Map<String, Object> opts) {
        return app.call(PulsarFixture.APP, scenario, opts);
    }

    /** Options of a scenario from key-value pairs. */
    protected static Map<String, Object> opts(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    protected static Map<String, String> props(String... kv) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /**
     * Spans of the Module with the given {@code messaging.operation.name}, in emission order (every Span, nested ones
     * included, is a record of the output).
     */
    protected List<TraceRecord> spans(String operation) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("pulsar".equals(attr(r, "messaging.system"))
                    && operation.equals(attr(r, "messaging.operation.name"))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord only(String operation) {
        List<TraceRecord> spans = spans(operation);
        if (spans.size() != 1) {
            throw new AssertionError("expected one " + operation + " Span, got " + describe(out));
        }
        return spans.get(0);
    }

    protected static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker() != null && r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** The w3c {@code traceparent} of a Span's own context. */
    protected static String traceparent(TraceRecord r) {
        return "00-" + ctx(r).getTraceIdHex() + "-" + ctx(r).getSpanIdHex() + "-01";
    }

    protected long zabbix(String key) {
        Object v = f.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    /** No processor of the Module failed into the agent's guard since the start. */
    protected void assertNoSpyErrors() {
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    protected String describe(List<TraceRecord> recs) {
        StringBuilder sb = new StringBuilder("[");
        synchronized (recs) {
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
        }
        return sb.append(']').toString();
    }
}
