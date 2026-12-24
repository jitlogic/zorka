package com.jitlogic.zorka.instrument.spring.task;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;

/**
 * Base of the {@code spring/task} tests: the agent with the Module and the Prometheus output, the fakes of Spring
 * Cloud Task's classes behind the agent's transformer, the emitted Spans, and a Probe that begins an {@code outer} Span at
 * {@code TaskScenarios.traced}.
 */
public abstract class TaskTestBase {

    static final String APP = "com.example.taskapp.TaskScenarios";

    static final String DURATION = "job_duration_seconds_count";
    static final String LAST_SUCCESS = "job_last_success_time_seconds";

    static final LocalDateTime BEGIN = LocalDateTime.of(2026, 12, 24, 1, 0);
    static final Consumer<String> GOOD = step -> { };

    protected GaugeScrape scrape;
    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Starts the agent; a test that starts it again stops it first ({@link #stopAgent}). */
    protected void start(String... props) {
        out.clear();
        scrape = new GaugeScrape();
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("spring/task", "metrics"))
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
        app = new TransformingLoader(f.agent(), "org.springframework.cloud.task.", "com.example.taskapp.");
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

    /** A task {@code nightly} with execution id 7 that takes 90 s. */
    protected Object task(Object exitCode, Consumer<String> steps) {
        return call("task", 7L, exitCode, "nightly", BEGIN, BEGIN.plusSeconds(90), steps);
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

    protected static boolean error(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** @return the class of the exception recorded in the Span, null without one */
    protected String exception(TraceRecord r) {
        Object e = r.getException();
        return e instanceof SymbolicException ? f.symbols().symbolName(((SymbolicException) e).getClassId()) : null;
    }

    /** The samples of a metric after a collection cycle. */
    protected List<String> samples(String metric) {
        return GaugeScrape.containing(scrape.collected(), metric + "{");
    }
}
