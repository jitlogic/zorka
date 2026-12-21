package com.jitlogic.zorka.instrument.messaging.amqp;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Base of the {@code messaging/amqp} tests that drive real instrumented calls through the fakes: an agent with the
 * Module, tracer and distributed tracing on and every trace kept, a capturing output and the loader of the fakes.
 */
public abstract class AmqpTestBase {

    protected static final String T = "0af7651916cd43dd8448eb211c80319c";
    protected static final String S = "b7ad6b7169203331";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Agent properties of the test; the base sets the Module, the tracer and zero minimum times. */
    protected InstrumentFixture.Builder fixture() {
        return InstrumentFixture.builder().modules("messaging/amqp").tracer(true).dtrace(true)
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
        app = new TransformingLoader(f.agent(), AmqpFixture.PREFIXES);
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
        return (Map<String, Object>) app.call(AmqpFixture.APP, scenario, args);
    }

    /** Options of a scenario from key-value pairs. */
    protected static Map<String, Object> opts(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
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
                if ("amqp".equals(attr(r, "messaging.system"))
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
