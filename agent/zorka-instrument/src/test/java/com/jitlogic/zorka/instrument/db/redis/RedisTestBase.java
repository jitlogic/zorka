package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Base of the {@code db/redis} tests that drive instrumented calls through the client fakes: an agent with the Module,
 * tracer and distributed tracing on, every trace kept, a capturing output and the loader of the fakes. Each test
 * starts the agent with {@link #start}.
 */
public abstract class RedisTestBase {

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private long spyErrors;

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        start((File) null, props);
    }

    /** As {@link #start(String...)}; the class files of {@code first} win over the fakes of the test sources. */
    protected void start(File first, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("db/redis").tracer(true).dtrace(true)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        configure(b);
        f = b.start();
        f.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return !(obj instanceof TraceRecord) || out.add((TraceRecord) obj);
            }
        });
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), first, "io.lettuce.", "redis.clients.", "org.apache.commons.pool2.",
            "org.springframework.data.redis.", "com.example.redisapp.");
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    /** For a test that needs more of the agent than the Module. */
    protected void configure(InstrumentFixture.Builder b) {
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
            f = null;
        }
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    /** Every {@code db} Span so far (nested ones included), in the order their traces were submitted. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                collect(r, null, ret);
            }
        }
        return ret;
    }

    /** A record starts a Span when it has a marker of its own; its Method Calls share it. */
    private void collect(TraceRecord r, TraceMarker outer, List<TraceRecord> into) {
        if (r.getMarker() != null && r.getMarker() != outer && "db".equals(name(r.getMarker().getTraceId()))) {
            into.add(r);
        }
        for (int i = 0; i < r.numChildren(); i++) {
            collect(r.getChild(i), r.getMarker(), into);
        }
    }

    /** Async Spans begun and not ended; they are in no {@link #spans()}. */
    protected int openSpans() {
        return ((LTracer) f.agent().getTracer()).getAsyncTable().size();
    }

    protected TraceRecord only() {
        List<TraceRecord> spans = spans();
        assertEquals("Spans", 1, spans.size());
        return spans.get(0);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /** The attributes of a Span whose names start with {@code db.}, {@code server.} or {@code error.}. */
    protected Map<String, String> attrs(TraceRecord r) {
        Map<String, String> ret = new TreeMap<String, String>();
        for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
            String n = name(e.getKey());
            if (n.startsWith("db.") || n.startsWith("server.") || n.startsWith("error.")) {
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

    /**
     * {@code db.client.operation.duration}: label values (system, namespace, operation, collection, server) and the
     * error type to the number of calls.
     */
    protected Map<String, Long> series() {
        Map<String, Long> ret = new TreeMap<String, Long>();
        StoredMetric<?> m = f.agent().getMetricStore().find("db.client.operation.duration");
        if (m != null) {
            for (Series<?> s : m.series()) {
                ret.put(Arrays.toString(s.labelValues()) + (s.errorType() != null ? " " + s.errorType() : ""),
                    ((CallCell) s.cell()).count());
            }
        }
        return ret;
    }

    protected static Map<String, Long> calls(Object... kv) {
        Map<String, Long> m = new TreeMap<String, Long>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], ((Number) kv[i + 1]).longValue());
        }
        return m;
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
