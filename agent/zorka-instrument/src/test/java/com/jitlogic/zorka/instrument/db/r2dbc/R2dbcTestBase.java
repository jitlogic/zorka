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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;
import org.junit.Before;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/** Agent with Module {@code db/r2dbc} over the fakes of the drivers, r2dbc-pool and Spring, driven step by step. */
public abstract class R2dbcTestBase {

    protected static final String APP = "com.example.r2dbcapp.R2dbcScenarios";
    /** The version families of r2dbc-postgresql. */
    protected static final String[] POSTGRES = {"pg-1.0", "pg-1.1"};

    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Module {@code db/r2dbc} whose maps hold only a few entries. */
    static final class LimitedModule extends AgentModule {

        final R2dbcSpans spans;

        LimitedModule(ModuleContext ctx, int max) {
            super(ctx);
            ProbeGroup group = ctx.group("r2dbc");
            spans = new R2dbcSpans(ctx, group, ctx.require(TracerModule.class).dtraceEnabled(), max);
            new R2dbcSpiProbes(ctx, group, spans).register();
            new SpringR2dbcProbes(ctx, group, spans).register();
            new PostgresqlProbes(ctx, group, spans).register();
            new H2Probes(ctx, group, spans).register();
        }
    }

    @Before
    public void startAgent() {
        start(null, true);
    }

    /** Restarts the agent, Module {@code metrics} included, with these properties ({@code key, value, …}). */
    protected void restart(boolean tracer, String... props) {
        stopAgent();
        start(null, tracer, props);
    }

    /** Restarts the agent, with the tracer and {@link LimitedModule}. @return its linking */
    protected R2dbcSpans restartLimited(int max, String... props) {
        stopAgent();
        start(ModuleCatalog.of(
            ModuleCatalog.entry("db/r2dbc", LimitedModule.class.getName(), ctx -> new LimitedModule(ctx, max)),
            builtin("tracer"), builtin("metrics")), true, props);
        return f.module(LimitedModule.class).spans;
    }

    private static ModuleCatalog.Entry builtin(String id) {
        for (ModuleCatalog.Entry e : BuiltinModules.catalog().entries()) {
            if (e.id().equals(id)) {
                return e;
            }
        }
        throw new AssertionError("no Module " + id);
    }

    /** @param catalog null for the built-in one */
    private void start(ModuleCatalog catalog, boolean tracer, String... props) {
        out.clear();
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("db/r2dbc", "metrics").tracer(tracer).dtrace(tracer)
            .prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        if (catalog != null) {
            b.catalog(catalog);
        }
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        TracerLib tracerLib = f.agent().getTracerLib();
        tracerLib.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return !(obj instanceof TraceRecord) || out.add((TraceRecord) obj); // metrics come here too
            }
        });
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("REQUEST").onEnter(tracerLib.begin("request", 0)).include(spy.byMethod(APP, "request")));
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        MainSubmitter.setTracer(f.agent().getTracer());
        app = new TransformingLoader(f.agent(), "io.r2dbc.", "org.h2.", "com.example.r2dbcapp.",
            "org.springframework.r2dbc.", "org.springframework.data.");
    }

    @After
    public void stopAgent() {
        MainSubmitter.setSubmitter(null);
        MainSubmitter.setTracer(null);
        if (f != null) {
            f.close();
            f = null;
        }
    }

    protected Object open(String kind) {
        return app.call(APP, "open", kind);
    }

    /** Runs the steps on this thread; returns what the subscriber has seen since the session was opened. */
    protected String steps(Object session, String... steps) {
        return (String) app.call(APP, "steps", session, steps);
    }

    /** Runs the steps on another thread, as the I/O thread of the driver would. */
    protected String io(Object session, String... steps) {
        List<Object> ret = Collections.synchronizedList(new ArrayList<Object>());
        Thread t = new Thread(() -> {
            try {
                ret.add(steps(session, steps));
            } catch (Throwable e) {
                ret.add(e);
            }
        });
        t.start();
        try {
            t.join(10000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        assertEquals("the thread has finished", 1, ret.size());
        if (ret.get(0) instanceof Throwable) {
            throw new AssertionError((Throwable) ret.get(0));
        }
        return (String) ret.get(0);
    }

    /** Runs the body in a request Span; returns that Span. */
    protected TraceRecord request(Callable<?> body) {
        app.call(APP, "request", body);
        synchronized (out) {
            for (int i = out.size() - 1; i >= 0; i--) {
                if ("request".equals(type(out.get(i)))) {
                    return out.get(i);
                }
            }
        }
        throw new AssertionError("no request Span");
    }

    protected String type(TraceRecord r) {
        return f.symbols().symbolName(r.getTraceId());
    }

    protected Object attr(TraceRecord r, String name) {
        return r.getAttr(f.symbols().symbolId(name));
    }

    /** The {@code db} Spans in the order they ended. */
    protected List<TraceRecord> spans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if ("db".equals(type(r))) {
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

    /** The one Span so far, ended without an error, and the one call counted. */
    protected TraceRecord onlySpan(String outcome) {
        TraceRecord span = onlySpan();
        assertEquals(outcome, attr(span, "zorka.db.async.outcome"));
        assertFalse(isError(span));
        assertNull(attr(span, "error.type"));
        assertEquals(series().toString(), 1, calls());
        return span;
    }

    protected static boolean isError(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    protected static void assertChildOf(TraceRecord parent, TraceRecord child) {
        assertEquals(parent.getMarker().getDstate().getTraceId1(), child.getMarker().getDstate().getTraceId1());
        assertEquals(parent.getMarker().getDstate().getTraceId2(), child.getMarker().getDstate().getTraceId2());
        assertEquals(parent.getMarker().getDstate().getSpanId(), child.getMarker().getDstate().getParentId());
        assertNotEquals(parent.getMarker().getDstate().getSpanId(), child.getMarker().getDstate().getSpanId());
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

    /** One garbage collection, and time for the reference queues: a second one would hide what holds on for longer. */
    protected static void collect() {
        ReferenceQueue<Object> queue = new ReferenceQueue<Object>();
        WeakReference<Object> canary = new WeakReference<Object>(new Object(), queue);
        System.gc();
        try {
            assertSame("the canary is collected", canary, queue.remove(5000));
            Thread.sleep(50);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What found no place, since the JVM started. */
    protected static long overflow() {
        return AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
    }

    protected long calls() {
        long n = 0;
        for (long c : series().values()) {
            n += c;
        }
        return n;
    }
}
