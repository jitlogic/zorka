package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Base of the {@code db/couchbase} tests that drive real instrumented calls through the fakes: an agent with the
 * Module, tracer and distributed tracing on, every trace kept, a capturing output and the loader of the fakes. Each
 * test starts the agent with {@link #start}.
 */
public abstract class CouchbaseTestBase {

    protected static final String APP = "com.example.couchbaseapp.CouchbaseScenarios";
    /** {@code CouchbaseScenarios.KEY}: the document id in every SDK exception message. */
    protected static final String KEY = "secret-key-1";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private long spyErrors;

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("db/couchbase").tracer(true).dtrace(true)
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
        app = new TransformingLoader(f.agent(), "com.couchbase.client.", "org.springframework.data.couchbase.",
            "com.example.couchbaseapp.");
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Sends a request and completes it with a status, dispatched to {@code cb1:11210}. */
    protected void exchange(Object request, String status) {
        call("send", request);
        call("dispatch", request, "cb1", 11210);
        call("succeed", request, status);
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    /** Every {@code db} Span so far, in the order they ended. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (r.getMarker() != null && "db".equals(name(r.getMarker().getTraceId()))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord only() {
        List<TraceRecord> spans = spans();
        assertEquals("Spans", 1, spans.size());
        return spans.get(0);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /** The attributes of a Span whose names start with {@code db.}, {@code server.}, {@code spring.} or {@code error.}. */
    protected Map<String, String> attrs(TraceRecord r) {
        Map<String, String> ret = new TreeMap<String, String>();
        for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
            String n = name(e.getKey());
            if (n.startsWith("db.") || n.startsWith("server.") || n.startsWith("spring.") || n.startsWith("error.")) {
                ret.put(n, String.valueOf(e.getValue()));
            }
        }
        return ret;
    }

    protected static Map<String, String> map(String... kv) {
        Map<String, String> m = new TreeMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    protected long zabbix(String key) {
        Object v = f.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    /** No attribute and no exception message, causes included, of any submitted record holds the text. */
    protected void assertNowhere(String text) {
        synchronized (out) {
            for (TraceRecord r : out) {
                assertNotIn(r, text);
            }
        }
    }

    private void assertNotIn(TraceRecord r, String text) {
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                assertFalse(name(e.getKey()), String.valueOf(e.getValue()).contains(text));
            }
        }
        for (SymbolicException e = (SymbolicException) r.getException(); e != null; e = e.getCause()) {
            assertFalse(e.getMessage(), String.valueOf(e.getMessage()).contains(text));
        }
        for (int i = 0; i < r.numChildren(); i++) {
            assertNotIn(r.getChild(i), text);
        }
    }

    /** No processor of the Module failed into the agent's guard since the start. */
    protected void assertNoSpyErrors() {
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
