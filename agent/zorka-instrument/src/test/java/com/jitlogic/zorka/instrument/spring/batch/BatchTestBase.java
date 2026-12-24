package com.jitlogic.zorka.instrument.spring.batch;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;

/**
 * Base of the {@code spring/batch} tests: the agent with the Module and the Prometheus output, the fakes of Spring
 * Batch's classes behind the agent's transformer, the emitted Spans, and a Probe that begins an {@code outer} Span at
 * {@code BatchScenarios.traced}.
 */
public abstract class BatchTestBase {

    static final String APP = "com.example.batchapp.BatchScenarios";

    static final String DURATION = "job_duration_seconds_count";
    static final String LAST_SUCCESS = "job_last_success_time_seconds";
    static final String STEP_DURATION = "job_step_duration_seconds_count";
    static final String STEP_ITEMS = "job_step_items_total";

    static final List<Throwable> NONE = Collections.emptyList();

    protected GaugeScrape scrape;
    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Starts the agent; a test that starts it again stops it first ({@link #stopAgent}). */
    protected void start(String... props) {
        out.clear();
        scrape = new GaugeScrape();
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("spring/batch", "metrics"))
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
        TracerLib tracer = f.agent().getTracerLib();
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                if (obj instanceof TraceRecord) {
                    out.add((TraceRecord) obj);
                }
                return true;
            }
        });
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("OUTER").onEnter(tracer.begin("outer", 0)).include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), "org.springframework.batch.", "com.example.batchapp.");
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
            scrape.close();
            f = null;
        }
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Runs the body in an {@code outer} Span on this thread. */
    protected void traced(Runnable body) {
        call("traced", (Callable<?>) () -> {
            body.run();
            return null;
        });
    }

    protected Object job(int major, String status, List<Throwable> failures, Runnable body) {
        return call("job", major, "nightly", status, failures, body);
    }

    protected Object step(int major, String status, List<Throwable> failures, Runnable body) {
        return call("step", major, "nightly", "load", status, failures, new long[] {100, 97, 0, 3, 11, 3}, body);
    }

    /** Emitted Spans of a Trace Type. */
    protected List<TraceRecord> spans(String traceType) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (traceType.equals(f.symbols().symbolName(r.getMarker().getTraceId()))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord onlySpan(String traceType) {
        List<TraceRecord> spans = spans(traceType);
        assertEquals("Spans of type " + traceType, 1, spans.size());
        return spans.get(0);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /** @return the Span around this one on its thread, null for a Root Span */
    protected static TraceRecord enclosing(TraceRecord span) {
        TraceRecord r = span.getParent();
        while (r != null && !r.hasFlag(TraceRecord.TRACE_BEGIN)) {
            r = r.getParent();
        }
        return r;
    }

    protected static boolean error(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** The samples of a metric after a collection cycle. */
    protected List<String> samples(String metric) {
        return GaugeScrape.containing(scrape.collected(), metric + "{");
    }
}
