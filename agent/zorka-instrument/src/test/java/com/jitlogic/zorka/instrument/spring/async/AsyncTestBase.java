/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Base of the {@code spring/async} tests that drive real instrumented calls through the fakes of Spring's classes:
 * the agent with the Module, a capturing output and a Probe that begins an {@code outer} Span at
 * {@code AsyncScenarios.traced}.
 */
public abstract class AsyncTestBase {

    static final String APP = "com.example.asyncapp.AsyncScenarios";

    /** Packages of the fakes, loaded through the agent's transformer. */
    private static final String[] PREFIXES = {"org.springframework.aop.interceptor.", "org.aopalliance.intercept.",
        "com.example.asyncapp."};

    protected InstrumentFixture f;
    protected TransformingLoader app;
    /** One worker thread, {@code adhoc-3}. */
    protected ThreadPoolExecutor pool;
    private final List<TraceRecord> out = new ArrayList<TraceRecord>();

    protected void start(String... props) {
        startWith(new String[] {"spring/async"}, props);
    }

    protected void startWith(String[] modules, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules(modules).tracer(true)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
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
        spy.add(spy.instance("OUTER").onEnter(tracer.begin("outer", 0)).include(spy.byMethod(APP, "traced")));
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
        pool = (ThreadPoolExecutor) Executors.newFixedThreadPool(1, r -> new Thread(r, "adhoc-3"));
    }

    @After
    public void stopAgent() {
        if (pool != null) {
            pool.shutdownNow();
        }
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
    }

    /** Runs the body in an {@code outer} Span on this thread. */
    protected Object traced(Callable<?> body) {
        return app.call(APP, "traced", body);
    }

    /** An interceptor whose {@code @Async} methods run on {@code delegate}, through an executor with these names. */
    protected Object interceptor(Executor delegate, String prefix, String beanName) {
        return app.call(APP, "interceptor", app.call(APP, "executor", delegate, prefix, beanName));
    }

    /** Calls {@code Worker.work} (returns its Future) or {@code Worker.fire} (null) as {@code @Async} method. */
    protected Future<?> async(Object interceptor, String method, Callable<?> body) {
        return (Future<?>) app.call(APP, "call", interceptor, method, body);
    }

    @SuppressWarnings("unchecked")
    protected List<Throwable> uncaught(Object interceptor) {
        return (List<Throwable>) app.call(APP, "uncaught", interceptor);
    }

    /** Runs the body on the pool's worker thread, after all tasks submitted before it. */
    protected <T> T onWorker(Callable<T> body) throws Exception {
        return pool.submit(body).get(10, TimeUnit.SECONDS);
    }

    protected void awaitWorker() throws Exception {
        onWorker(() -> null);
    }

    protected int tableSize() {
        return ((LTracer) f.agent().getTracer()).getAsyncTable().size();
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

    protected static void assertChild(TraceRecord parent, TraceRecord child) {
        assertEquals(parent.getMarker().getDstate().getTraceId1(), child.getMarker().getDstate().getTraceId1());
        assertEquals(parent.getMarker().getDstate().getTraceId2(), child.getMarker().getDstate().getTraceId2());
        assertEquals(parent.getMarker().getDstate().getSpanId(), child.getMarker().getDstate().getParentId());
        assertTrue(child.getMarker().getDstate().getSpanId() != 0);
    }
}
