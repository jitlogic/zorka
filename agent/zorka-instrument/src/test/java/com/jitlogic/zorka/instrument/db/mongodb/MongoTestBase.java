package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;
import org.junit.Before;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

/** Agent with Module {@code db/mongodb} over the driver and Spring Data fakes, driven by the scenarios. */
public abstract class MongoTestBase {

    protected static final String APP = "com.example.mongoapp.MongoScenarios";
    protected static final String COMMAND_EXCEPTION = "com.mongodb.MongoCommandException";

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    @Before
    public void startAgent() {
        start(true);
    }

    /** Restarts the agent with these properties ({@code key, value, …}). */
    protected void restart(boolean tracer, String... props) {
        stopAgent();
        out.clear();
        start(tracer, props);
    }

    protected InstrumentFixture.Builder builder(boolean tracer) {
        return InstrumentFixture.builder().modules("db/mongodb").tracer(tracer).dtrace(tracer)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
    }

    private void start(boolean tracer, String... props) {
        InstrumentFixture.Builder b = builder(tracer);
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
        app = new TransformingLoader(f.agent(), "com.mongodb.", "org.bson.", "com.example.mongoapp.",
            "org.springframework.data.mongodb.");
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
            f = null;
        }
    }

    /** Makes a method of the scenarios an {@code http} Span, as that of a request. */
    protected void traceRequests(String method) {
        traceRequests(APP, method);
    }

    /** As {@link #traceRequests(String)}, for a method of another class. */
    protected void traceRequests(String type, String method) {
        SpyLib spy = f.agent().getSpyLib();
        TracerLib tracer = f.agent().getTracerLib();
        spy.add(spy.instrument("REQUEST")
            .include(spy.byMethod(type, method))
            .onEnter(tracer.begin("http", 0), tracer.injectContext(Tracer.DFK_CLIENT, null, null)));
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** The {@code db} Spans in emission order. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("mongodb".equals(attr(r, "db.system.name"))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    /** The {@code db} Spans of a collection. */
    protected List<TraceRecord> spansOf(String collection) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord r : spans()) {
            if (collection.equals(attr(r, "db.collection.name"))) {
                ret.add(r);
            }
        }
        return ret;
    }

    protected TraceRecord onlySpan() {
        List<TraceRecord> spans = spans();
        assertEquals("Spans", 1, spans.size());
        return spans.get(0);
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
}
