package com.jitlogic.zorka.instrument.apache.camel;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Base of the {@code apache/camel} tests that send exchanges through the instrumented fakes: an agent with the Module,
 * {@code http} and the fixture Module {@code test/http-ext} (the outer Span of the {@code outer} flag), tracer and
 * distributed tracing on, every trace and call kept, a capturing output and the loader of the fakes.
 */
public abstract class CamelTestBase {

    protected static final String APP = "com.example.camelapp.CamelScenarios";
    protected static final Map<String, Object> NONE = Collections.emptyMap();

    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.http())
            .modules("apache/camel", "http", "test/http-ext", "metrics").tracer(true).dtrace(true)
            .prop("tracer.propagation", "w3c")
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0")
            .prop("metrics", "yes").prop("zorka.mbs.autoregister", "no");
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
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), "org.apache.camel.", "com.example.camelapp.", "com.example.http.");
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
    }

    /** One exchange through route {@code orders}; see {@code CamelScenarios.send}. */
    protected String send(String steps, String flags, Map<String, Object> headers) {
        return (String) app.call(APP, "send", steps, flags, headers);
    }

    protected String send(String steps, String flags) {
        return send(steps, flags, NONE);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected String type(TraceRecord r) {
        return f.symbols().symbolName(r.getMarker().getTraceId());
    }

    /** The emitted Spans, each with its Call Tree; a nested Span is emitted on its own. In emission order. */
    protected List<TraceRecord> emitted() {
        synchronized (out) {
            return new ArrayList<TraceRecord>(out);
        }
    }

    protected void forget() {
        out.clear();
    }

    /** The emitted Spans of a Trace Type that have this attribute (null: all of the type). */
    protected List<TraceRecord> spans(String traceType, String attr) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord r : emitted()) {
            if (traceType.equals(type(r)) && (attr == null || attr(r, attr) != null)) {
                ret.add(r);
            }
        }
        return ret;
    }

    protected List<TraceRecord> routes() {
        return spans("integration", "integration.route");
    }

    protected List<TraceRecord> sends() {
        return spans("integration", "integration.endpoint");
    }

    protected static TraceRecord only(List<TraceRecord> spans) {
        assertEquals("one Span", 1, spans.size());
        return spans.get(0);
    }

    protected static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** Value of a key of the family {@code integration.route}; 0 when the series is not there. */
    protected long metric(String stat, String args) {
        Object v = f.zabbix("integration.route." + stat + "[" + args + "]");
        return v instanceof Number ? ((Number) v).longValue() : 0;
    }

    /** Checks that exactly {@code calls} exchanges of route {@code orders} were recorded, and no others. */
    protected void assertRecorded(long calls, long errors) {
        assertEquals("calls of orders", calls, metric("calls", "orders"));
        assertEquals("calls of all routes", calls, metric("calls", ""));
        assertEquals("errors of orders", errors, metric("errors", "orders"));
    }
}
