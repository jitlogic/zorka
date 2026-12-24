package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.CounterCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;
import org.junit.Before;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Agent with Module {@code messaging/rabbit} over the spring-rabbit and amqp-client fakes, driven through
 * {@code com.example.rabbitapp.RabbitScenarios}: real matchers, guards, tracer and metric store.
 */
public abstract class RabbitTestBase {

    protected static final String T = "0af7651916cd43dd8448eb211c80319c";
    protected static final String S = "b7ad6b7169203331";
    protected static final String APP = "com.example.rabbitapp.RabbitScenarios";

    protected static final String SENT = "messaging.client.sent.messages";
    protected static final String OPERATION = "messaging.client.operation.duration";
    protected static final String PROCESS = "messaging.process.duration";
    protected static final String CONSUMED = "messaging.client.consumed.messages";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Properties of a test that restarts the agent ({@link #restartWith}); applied last. */
    private final Map<String, String> extraProps = new TreeMap<String, String>();

    protected InstrumentFixture.Builder fixture() {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("messaging/rabbit").tracer(true).dtrace(true)
            .prop("tracer.propagation", "w3c")
            .prop("tracer.min.trace.time", "0");
        for (Map.Entry<String, String> e : extraProps.entrySet()) {
            b.prop(e.getKey(), e.getValue());
        }
        return b;
    }

    /** Restarts the agent with one more property, for the properties the fixture default does not allow. */
    protected void restartWith(String key, String value) {
        stopAgent();
        out.clear();
        extraProps.put(key, value);
        startAgent();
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
        app = new TransformingLoader(f.agent(), "org.springframework.amqp.", "org.springframework.rabbit.", "com.rabbitmq.", "com.example.rabbitapp.");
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
        return (Map<String, Object>) app.call(APP, scenario, args);
    }

    /** Options of a scenario from key-value pairs. */
    protected static Map<String, Object> opts(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> wire(Map<String, Object> r) {
        return (Map<String, Object>) r.get("wire");
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /**
     * Spans of the Module with the operation type given ({@code send}, {@code process}), in emission order: submitted
     * ones and those nested in a submitted trace, each once (by its marker).
     */
    protected List<TraceRecord> spans(String operationType) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        synchronized (out) {
            for (TraceRecord r : out) {
                collect(r, operationType, ret, seen);
            }
        }
        return ret;
    }

    private void collect(TraceRecord r, String operationType, List<TraceRecord> ret, Set<Object> seen) {
        if ("rabbitmq".equals(attr(r, "messaging.system"))
            && operationType.equals(attr(r, "messaging.operation.type"))
            && seen.add(r.getMarker() != null ? r.getMarker() : r)) {
            ret.add(r);
        }
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                collect(c, operationType, ret, seen);
            }
        }
    }

    protected TraceRecord onlySpan(String operationType) {
        List<TraceRecord> spans = spans(operationType);
        if (spans.size() != 1) {
            throw new AssertionError("expected one " + operationType + " Span, got " + describe(out));
        }
        return spans.get(0);
    }

    protected static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    protected static String traceparent(TraceRecord r) {
        return "00-" + ctx(r).getTraceIdHex() + "-" + ctx(r).getSpanIdHex() + "-01";
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** Series of a metric: label values (and the error type of a call metric) to the counter value or call count. */
    protected Map<String, Long> series(String otelName) {
        Map<String, Long> ret = new TreeMap<String, Long>();
        StoredMetric<?> m = f.agent().getMetricStore().find(otelName);
        if (m == null) {
            return ret;
        }
        for (Series<?> s : m.series()) {
            Object c = s.cell();
            long v = c instanceof CounterCell ? ((CounterCell) c).value() : ((CallCell) c).count();
            ret.put(Arrays.toString(s.labelValues()) + (s.errorType() != null ? " " + s.errorType() : ""), v);
        }
        return ret;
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
