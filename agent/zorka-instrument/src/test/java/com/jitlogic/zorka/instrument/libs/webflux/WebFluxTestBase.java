package com.jitlogic.zorka.instrument.libs.webflux;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Base of the {@code libs/webflux} tests: an agent with {@code http}, {@code libs/webflux} and the fixture Module
 * {@code test/http-ext} (tracer and distributed tracing on, every trace kept), a capturing output, and the fakes of
 * Reactor Netty, reactor-core and spring-web(flux) with the fake application, loaded through the agent's transformer.
 */
public abstract class WebFluxTestBase {

    protected static final String T = "0af7651916cd43dd8448eb211c80319c";
    protected static final String S = "b7ad6b7169203331";

    static final String[] PREFIXES = {"reactor.", "io.netty.", "org.springframework.web.server.",
        "org.springframework.web.reactive.", "org.springframework.http.server.", "com.example.webflux.",
        "com.example.http.ExtCalls", "com.example.http.TestServlet", "org.springframework.http.codec.",
        "org.springframework.core.codec.", "org.springframework.http.ReactiveHttp",
        "org.springframework.cloud.gateway.handler."};
    static final String APP = "com.example.webflux.WebFluxScenarios";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;

    /** Starts the agent with the given Modules ({@code test/http-ext} is added) and properties (key, value pairs). */
    protected void startWith(String[] modules, String... props) {
        if (savedScheduler == null) {
            savedScheduler = TaskScheduler.instance();
        }
        taskScheduler = TestTaskScheduler.instance();
        String[] ids = new String[modules.length + 1];
        System.arraycopy(modules, 0, ids, 0, modules.length);
        ids[modules.length] = "test/http-ext";
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.http())
            .modules(ids).tracer(true).dtrace(true)
            .prop("tracer.propagation", "w3c")
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        f.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        });
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    protected void start(String... props) {
        startWith(new String[]{"http", "libs/webflux"}, props);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        MainSubmitter.setTracer(null);
        if (f != null) {
            f.close();
        }
        if (savedScheduler != null) {
            Field instance = TaskScheduler.class.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, savedScheduler);
        }
    }

    /** A scenario map from key, value pairs (see {@code WebFluxScenarios}). */
    protected static Map<String, Object> spec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> serve(Object... kv) {
        return (Map<String, Object>) app.call(APP, "serve", spec(kv));
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Runs a collection cycle (gauges, expiry) and reads a Zabbix key. */
    protected Object zabbix(String key) {
        taskScheduler.runCycle("*");
        return f.zabbix(key);
    }

    protected long calls(String labels) {
        return ((Number) f.zabbix("http.server.calls[" + labels + "]")).longValue();
    }

    protected double active() {
        return ((Number) zabbix("http.server.active_requests.value")).doubleValue();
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

    /** The server Spans: records with {@code span.kind=SERVER}. */
    protected List<TraceRecord> serverSpans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("SERVER".equals(attrs(r).get("span.kind"))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord onlyServerSpan() {
        List<TraceRecord> spans = serverSpans();
        if (spans.size() != 1) {
            throw new AssertionError("expected one server Span, got " + describe(out));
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
