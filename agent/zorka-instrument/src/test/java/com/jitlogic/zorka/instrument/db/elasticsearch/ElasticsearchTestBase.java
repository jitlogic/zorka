package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Base of the {@code db/elasticsearch} tests that drive real instrumented calls through the fakes: an agent with the
 * Modules, tracer and distributed tracing on and every trace kept, a capturing output and the loader of the fakes.
 */
public abstract class ElasticsearchTestBase {

    static final String APP = "co.elastic.clients.fixture.EsFixture";
    static final String[] CLIENTS = {"8.5", "8x", "9x"};

    private static final String[] PREFIXES = {"co.elastic.clients.", "org.elasticsearch.client.",
        "org.apache.http.impl.nio.client.", "org.apache.hc.client5.http.impl.async.",
        "org.springframework.data.elasticsearch."};

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private long spyErrors;

    protected void start(String[] modules, String... props) {
        Wire.reset();
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules(modules).tracer(true).dtrace(true)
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
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    protected void start() {
        start(new String[] {"db/elasticsearch"});
    }

    @After
    public void stopAgent() {
        Wire.reset();
        MainSubmitter.setSubmitter(null);
        MainSubmitter.setTracer(null);
        if (f != null) {
            f.close();
        }
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** @return what the application's call throws, a checked exception as itself; null when it returns */
    protected Throwable thrown(String method, Object... args) {
        try {
            call(method, args);
            return null;
        } catch (IllegalStateException e) {
            return e.getCause() != null ? e.getCause() : e;
        } catch (RuntimeException e) {
            return e;
        }
    }

    /** @return the per-thread slot of the Module's Probes on this thread */
    protected Object slot() {
        return f.module(ElasticsearchModule.class).probes().current();
    }

    /**
     * @return true when the calling thread is still covered (or has a client request): HTTP client tracing would be
     *         off on it
     */
    protected boolean covered() {
        return f.module(HttpModule.class).clientActive();
    }

    /** The {@code db} Spans of the Module, in the order they were submitted. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("elasticsearch".equals(attrs(r).get("db.system.name"))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord onlySpan() {
        List<TraceRecord> spans = spans();
        assertEquals(describe(), 1, spans.size());
        return spans.get(0);
    }

    protected Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(f.symbols().symbolName(e.getKey()), e.getValue());
            }
        }
        return ret;
    }

    protected String type(TraceRecord r) {
        return f.symbols().symbolName(r.getMarker().getTraceId());
    }

    protected String describe() {
        StringBuilder sb = new StringBuilder();
        synchronized (out) {
            for (TraceRecord r : out) {
                sb.append(f.symbols().symbolName(r.getClassId())).append('.')
                    .append(f.symbols().symbolName(r.getMethodId())).append(' ').append(attrs(r)).append("; ");
            }
        }
        return sb.toString();
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** No attribute and no recorded exception message holds a marker the fakes put into ids, headers and messages. */
    protected void assertNothingSecret() {
        synchronized (out) {
            for (TraceRecord r : out) {
                assertFalse(describe(), attrs(r).toString().contains("secret"));
                for (Object e = r.getException(); e instanceof SymbolicException; e = ((SymbolicException) e).getCause()) {
                    String message = ((SymbolicException) e).getMessage();
                    assertFalse(message, message != null && message.contains("secret"));
                }
            }
        }
    }

    protected long zabbix(String key) {
        Object v = f.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    /** No processor of the Module failed into the agent's guard since the start. */
    protected void assertNoSpyErrors() {
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
