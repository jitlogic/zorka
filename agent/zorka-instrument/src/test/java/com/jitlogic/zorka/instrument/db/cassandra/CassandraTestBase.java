package com.jitlogic.zorka.instrument.db.cassandra;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.metrics.CallCell;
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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

/** Agent with Module {@code db/cassandra} over the java-driver and Spring Data fakes, driven by the scenarios. */
public abstract class CassandraTestBase {

    protected static final String APP = "com.example.cassandraapp.CassandraScenarios";
    protected static final String INVALID_QUERY =
        "com.datastax.oss.driver.api.core.servererrors.InvalidQueryException";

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

    private void start(boolean tracer, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("db/cassandra").tracer(tracer).dtrace(tracer)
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
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), "com.datastax.", "com.example.cassandraapp.",
            "org.springframework.data.cassandra.");
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
            f = null;
        }
    }

    /** One request ({@code CassandraScenarios.request}); returns the number of decoded values. */
    protected int request(String kind, boolean insideConstructor, String... ends) {
        return (Integer) app.call(APP, "request", kind, insideConstructor, ends);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** The request Spans in emission order. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("cassandra".equals(attr(r, "db.system.name"))) {
                    ret.add(r);
                }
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
