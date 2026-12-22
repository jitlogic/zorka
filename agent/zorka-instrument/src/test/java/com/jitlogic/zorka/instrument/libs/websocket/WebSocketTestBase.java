package com.jitlogic.zorka.instrument.libs.websocket;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Base of the {@code libs/websocket} tests that drive real instrumented calls through the fakes: an agent with the
 * Module and {@code metrics} (tracer on, every trace kept), a capturing output, the Prometheus text and the loader of
 * the fakes.
 */
public abstract class WebSocketTestBase {

    protected static final String GAUGE = "websocket_server_active_sessions";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected GaugeScrape metrics;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        start(true, props);
    }

    /** Starts the agent with the tracer on or off and these properties on top of the base's. */
    protected void start(boolean tracer, String... props) {
        metrics = new GaugeScrape();
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog())
            .modules("libs/websocket", "metrics").tracer(tracer)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0"));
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
        metrics.attach(f);
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), WebSocketFixture.PREFIXES);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        MainSubmitter.setTracer(null);
        if (f != null) {
            f.close();
        }
        if (metrics != null) {
            metrics.close();
        }
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> call(String method, Object... args) {
        return (Map<String, Object>) app.call(WebSocketFixture.APP, method, args);
    }

    protected Map<String, Object> messages(String chain, String uri, String... payloads) {
        return call("messages", chain, uri, Arrays.asList(payloads));
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    protected Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(name(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    /** Emitted traces of a Trace Type, in emission order. */
    protected List<TraceRecord> traces(String traceType) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (r.getMarker() != null && traceType.equals(name(r.getMarker().getTraceId()))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected List<TraceRecord> ws() {
        return traces("websocket");
    }

    protected TraceRecord onlyWs() {
        List<TraceRecord> t = ws();
        if (t.size() != 1) {
            throw new AssertionError("expected one websocket trace, got " + describe(out));
        }
        return t.get(0);
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** Runs a collection cycle and reads the gauge from the Prometheus text (-1 when absent). */
    protected double gauge() {
        metrics.cycle();
        for (String l : metrics.scrape()) {
            if (l.startsWith(GAUGE + " ") || l.startsWith(GAUGE + "{")) {
                return Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
            }
        }
        return -1;
    }

    protected String describe(List<TraceRecord> recs) {
        StringBuilder sb = new StringBuilder("[");
        synchronized (recs) {
            for (TraceRecord r : recs) {
                sb.append(r.getMarker() != null ? name(r.getMarker().getTraceId()) : "-").append(':')
                    .append(name(r.getClassId())).append('.').append(name(r.getMethodId())).append(' ')
                    .append(attrs(r)).append("; ");
            }
        }
        return sb.append(']').toString();
    }
}
