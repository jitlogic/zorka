package com.jitlogic.zorka.instrument.db;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Base of the {@code hazelcast} and {@code infinispan} tests that drive real instrumented calls through the fakes: an
 * agent with the Module, tracer and distributed tracing on and every trace kept, a capturing output and a loader of
 * the fakes. Each test starts the agent with {@link #start(String, TransformingLoaderFactory, String...)}.
 */
public abstract class MapTestBase {

    /** Makes the loader of the fakes for a started agent. */
    public interface TransformingLoaderFactory {
        TransformingLoader loader(InstrumentFixture f);
    }

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private long spyErrors;

    protected void start(String module, TransformingLoaderFactory loader, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules(module).tracer(true).dtrace(true)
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
        app = loader.loader(f);
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
    }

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

    /** The {@code db} Spans, in emission order. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (attr(r, "db.system.name") != null) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord only() {
        List<TraceRecord> spans = spans();
        assertEquals(describe(out), 1, spans.size());
        return spans.get(0);
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker() != null && r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    protected long zabbix(String key) {
        Object v = f.zabbix(key);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    /** No Span or metric series holds the marker of the keys and values of the fakes. */
    protected void assertNoKeysOrValues() {
        String text = describe(out) + f.zabbix("db.client.discovery");
        assertFalse(text, text.contains("s3cret"));
    }

    /** No processor of the Module failed into the agent's guard since the start. */
    protected void assertNoSpyErrors() {
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    /** The records with their attributes and exceptions, the Method Calls inside them included. */
    protected String describe(List<TraceRecord> recs) {
        StringBuilder sb = new StringBuilder("[");
        synchronized (recs) {
            for (TraceRecord r : recs) {
                describe(sb, r);
                sb.append("; ");
            }
        }
        return sb.append(']').toString();
    }

    private void describe(StringBuilder sb, TraceRecord r) {
        sb.append(r.getMarker() != null ? name(r.getMarker().getTraceId()) : "-").append(':')
            .append(name(r.getClassId())).append('.').append(name(r.getMethodId())).append(' ');
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                sb.append(name(e.getKey())).append('=').append(e.getValue()).append(' ');
            }
        }
        for (Object e = r.getException(); e instanceof SymbolicException; e = ((SymbolicException) e).getCause()) {
            SymbolicException ex = (SymbolicException) e;
            sb.append("exception=").append(name(ex.getClassId())).append(": ").append(ex.getMessage()).append(' ');
        }
        for (int i = 0; i < r.numChildren(); i++) {
            sb.append("{ ");
            describe(sb, r.getChild(i));
            sb.append("} ");
        }
    }
}
