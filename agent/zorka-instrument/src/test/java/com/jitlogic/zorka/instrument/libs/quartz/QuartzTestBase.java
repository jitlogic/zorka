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
package com.jitlogic.zorka.instrument.libs.quartz;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Base of the {@code libs/quartz} tests: the agent with the Module and the Prometheus output, the fakes of Quartz's
 * classes and jobs behind the agent's transformer, and the emitted Spans.
 */
public abstract class QuartzTestBase {

    private static final String APP = "com.example.quartzapp.QuartzScenarios";

    static final String DURATION = "job_duration_seconds";
    static final String DELAY = "job_schedule_delay_seconds";
    static final String LAST_SUCCESS = "job_last_success_time_seconds";
    static final String MISFIRES = "job_misfires_total";

    /** The planned time of the runs, and an actual start 250 ms later. */
    static final Date PLANNED = new Date(1700000000000L);
    static final Date FIRED = new Date(1700000000250L);

    protected final GaugeScrape scrape = new GaugeScrape();
    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = new ArrayList<TraceRecord>();

    protected void start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("libs/quartz", "metrics"))
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
        f.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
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
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), "org.quartz.", "com.example.quartzapp.");
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    /** One run of the job; a checked exception of the body comes as the cause of an {@code IllegalStateException}. */
    protected void execute(String kind, String name, Date fire, Date scheduled, Callable<?> body) {
        app.call(APP, "execute", kind, name, fire, scheduled, body);
    }

    protected Exception jobFailure() {
        return (Exception) app.call(APP, "failure");
    }

    protected void misfire(String job, Runnable listener) {
        app.call(APP, "misfire", job, listener);
    }

    /** Emitted Spans of Trace Type {@code job}. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("job".equals(f.symbols().symbolName(r.getMarker().getTraceId()))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord onlySpan() {
        List<TraceRecord> spans = spans();
        assertEquals("job Spans", 1, spans.size());
        return spans.get(0);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected static boolean error(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** The samples of a metric after a collection cycle. */
    protected List<String> samples(String metric) {
        return GaugeScrape.containing(scrape.collected(), metric + "{");
    }

    /** The value of the job's one sample; 0 without it. */
    protected double value(String metric, String job) {
        return scrape.value(metric, "job_system=\"quartz\"", "job_name=\"" + job + "\"");
    }

    protected void assertNoMetrics() {
        List<String> lines = scrape.collected();
        assertTrue(lines.toString(), GaugeScrape.containing(lines, "job_").isEmpty());
    }
}
