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
package com.jitlogic.zorka.instrument.spring.startup;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;

/**
 * Base of the {@code spring/startup} tests that drive real instrumented calls through the fake of
 * {@code SpringApplication}: the agent with the group on and a capturing output. The global minimum trace time is
 * high, so that only a Span begun with its own minimum of 0 comes out.
 */
public abstract class SpringStartupTestBase {

    static final String APP = "com.example.startupapp.StartupScenarios";

    /** Packages of the fakes, loaded through the agent's transformer. */
    private static final String[] PREFIXES = {"org.springframework.boot.", "org.springframework.context.",
        "com.example.startupapp."};

    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<TraceRecord> out = new ArrayList<TraceRecord>();

    protected void start(String... props) {
        startWith(new String[] {"spring/startup"}, props);
    }

    protected void startWith(String[] modules, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules(modules).tracer(true)
            .prop("spring.startup.instrument", "yes").prop("agent.attrs.local.service", "startup-test")
            .prop("tracer.min.trace.time", "600000").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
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
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
            f = null;
        }
        out.clear();
    }

    /** A {@code SpringApplication} with main class {@code DemoApplication} whose run does {@code body}. */
    protected Object application(Callable<?> body) {
        return app.call(APP, "application", app.call(APP, "mainClass"), body);
    }

    protected Object context(Map<String, ?> properties) {
        return app.call(APP, "context", app.call(APP, "environment", properties));
    }

    protected Object emptyContext() {
        return context(Collections.<String, Object>emptyMap());
    }

    protected Object run(Object application) {
        return app.call(APP, "run", application);
    }

    /** The emitted {@code startup} Spans. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("startup".equals(f.symbols().symbolName(r.getMarker().getTraceId()))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    protected TraceRecord onlySpan() {
        List<TraceRecord> spans = spans();
        assertEquals("startup Spans", 1, spans.size());
        return spans.get(0);
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    protected static boolean error(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }
}
