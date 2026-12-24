package com.jitlogic.zorka.instrument.db.neo4j;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Agent with Module {@code db/neo4j} over the fakes of the driver and of Spring Data Neo4j, driven by
 * {@code com.example.neo4japp.Neo4jScenarios}. Each test starts the agent with {@link #start}.
 */
public abstract class Neo4jTestBase {

    protected static final String APP = "com.example.neo4japp.Neo4jScenarios";
    protected static final String SECRET = "secret-value-1";
    protected static final String CLIENT_EXCEPTION = "org.neo4j.driver.exceptions.ClientException";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Starts the agent with these properties (key, value pairs) on top of the base's. */
    protected void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("db/neo4j").tracer(true).dtrace(true)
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
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instrument("TEST_REQUEST").onEnter(f.agent().getTracerLib().begin("test"))
            .include(spy.byMethod(APP, "request")));
        app = new TransformingLoader(f.agent(), "org.neo4j.", "org.springframework.data.neo4j.",
            "com.example.neo4japp.");
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
            f = null;
        }
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    protected void run(String api, boolean handlerOnIoThread, String cypher, String... ends) {
        call("run", api, handlerOnIoThread, cypher, ends);
    }

    protected String name(int symbol) {
        return f.symbols().symbolName(symbol);
    }

    /** Every record of a Trace Type, nested ones included, in emission order. */
    protected List<TraceRecord> records(String type) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                collect(r, type, ret);
            }
        }
        return ret;
    }

    private void collect(TraceRecord r, String type, List<TraceRecord> ret) {
        for (int i = 0; i < r.numChildren(); i++) {
            collect(r.getChild(i), type, ret);
        }
        if (r.getMarker() != null && type.equals(name(r.getMarker().getTraceId()))) {
            ret.add(r);
        }
    }

    protected List<TraceRecord> spans() {
        return records("db");
    }

    protected TraceRecord only() {
        List<TraceRecord> spans = spans();
        assertEquals("Spans", 1, spans.size());
        return spans.get(0);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** {@code db.client.operation.duration}: label values (and the error type) to the number of calls. */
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
}
