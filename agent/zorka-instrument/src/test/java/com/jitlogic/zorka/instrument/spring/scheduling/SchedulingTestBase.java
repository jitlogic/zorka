/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.spring.scheduling;

import com.jitlogic.zorka.api.Tracer;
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
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Base of the {@code spring/scheduling} tests: the agent with the Module and the Prometheus output, the fakes of
 * Spring's classes behind the agent's transformer, the emitted Spans, and a Probe that begins an {@code outer} Span
 * at {@code SchedulingScenarios.traced}.
 */
public abstract class SchedulingTestBase {

    static final String APP = "com.example.schedulingapp.SchedulingScenarios";

    static final String DURATION = "job_duration_seconds";
    static final String LAST_SUCCESS = "job_last_success_time_seconds";

    private static final String[] PREFIXES = {"org.springframework.scheduling.", "io.micrometer.observation.",
        "com.example.schedulingapp."};

    protected final GaugeScrape scrape = new GaugeScrape();
    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = new ArrayList<TraceRecord>();

    protected void start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("spring/scheduling", "metrics"))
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
                synchronized (out) {
                    if (obj instanceof TraceRecord) {
                        out.add((TraceRecord) obj);
                    }
                    return true;
                }
            }
        });
        SpyLib spy = f.agent().getSpyLib();
        boolean distributed = Arrays.asList(props).contains("tracer.distributed");
        spy.add(spy.instance("OUTER")
            .onEnter(tracer.begin("outer", 0), distributed ? tracer.dtraceInput(0, Tracer.DFK_SERVER) : null)
            .include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** Runs the body in an {@code outer} Span on this thread. */
    protected Object traced(Callable<?> body) {
        return call("traced", body);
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

    protected void assertJob(String name, TraceRecord span) {
        assertEquals("spring.scheduling", attr(span, "job.system"));
        assertEquals(name, attr(span, "job.name"));
    }

    protected static String name(String job) {
        return "job_name=\"" + job + "\"";
    }

    /** Runs of the job in {@code job.duration} without an error. */
    protected double succeeded(String job) {
        double all = 0;
        for (String line : GaugeScrape.containing(samples(DURATION + "_count"), name(job))) {
            if (!line.contains("error_type=")) {
                all += Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
            }
        }
        return all;
    }

    /** Runs of the job in {@code job.duration} with this error type. */
    protected double failed(String job, Class<?> error) {
        return scrape.value(DURATION + "_count", "job_system=\"spring.scheduling\"", name(job),
            "error_type=\"" + error.getName() + "\"");
    }

    /** The samples of a metric after a collection cycle. */
    protected List<String> samples(String metric) {
        return GaugeScrape.containing(scrape.collected(), metric + "{");
    }

    protected void assertNoMetrics() {
        assertTrue(scrape.collected().toString(), GaugeScrape.containing(scrape.collected(), "job_").isEmpty());
    }
}
