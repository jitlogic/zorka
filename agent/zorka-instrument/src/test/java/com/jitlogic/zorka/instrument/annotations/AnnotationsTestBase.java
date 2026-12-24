package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.slf4j.impl.ZorkaLogLevel;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * Base of the {@code annotations} tests: the agent with the Module and the Prometheus output, annotated classes of
 * {@code com.example.annotatedapp} behind the agent's transformer, the emitted Spans, the agent log, and a Probe that
 * begins an {@code outer} Span at {@code Outer.traced}, with a context of its own, as an HTTP request has, when
 * distributed tracing is on.
 */
public abstract class AnnotationsTestBase {

    static final String PACKAGE = "com.example.annotatedapp.";

    protected GaugeScrape scrape;
    protected InstrumentFixture f;
    protected TransformingLoader app;
    protected LogCapture log;
    /** Methods whose Span begins in a Probe of the test, which sets no agent attributes. */
    private final Set<String> probed = new HashSet<String>(Collections.singleton("traced"));
    private final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());

    /** Starts the agent with the tracer. */
    protected void start(String... props) {
        start(true, props);
    }

    /** Starts the agent; a test that starts it again stops it first ({@link #stopAgent}). */
    protected void start(boolean tracing, String... props) {
        out.clear();
        log = LogCapture.start();
        scrape = new GaugeScrape();
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(tracing)
            .modules("annotations", "metrics"))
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
        if (tracing) {
            SpyLib spy = f.agent().getSpyLib();
            spy.add(spy.instance("OUTER").onEnter(tracer.begin("outer", 0),
                f.module(TracerModule.class).dtraceEnabled() ? tracer.dtraceInput(0, Tracer.DFK_SERVER) : null)
                .include(spy.byMethod(PACKAGE + "Outer", "traced")));
        }
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PACKAGE);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
            scrape.close();
            log.close();
            f = null;
        }
    }

    /** Calls a public static method of {@code com.example.annotatedapp.<type>}. */
    protected Object call(String type, String method, Object... args) {
        return app.call(PACKAGE + type, method, args);
    }

    /** As {@link #call}, in an {@code outer} Span on this thread. */
    protected Object traced(final String type, final String method, final Object... args) {
        return call("Outer", "traced", (Callable<Object>) () -> call(type, method, args));
    }

    /** @return what the transformer makes of a class, null when it leaves it alone */
    protected byte[] transform(String type) {
        String internal = (PACKAGE + type).replace('.', '/');
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(internal + ".class")) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = is.read(buf)) > 0; ) {
                bos.write(buf, 0, n);
            }
            return f.agent().getClassTransformer().transform(new ClassLoader(getClass().getClassLoader()) { },
                internal, null, null, bos.toByteArray());
        } catch (IOException | java.lang.instrument.IllegalClassFormatException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static Map<String, Object> map(Object... namesAndValues) {
        Map<String, Object> ret = new TreeMap<String, Object>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            ret.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return ret;
    }

    /** Adds a Probe, as another Module would, that begins a {@code job} Span on a method; before its class is loaded. */
    protected void beginJobAt(String type, String method) {
        probed.add(method);
        SpyLib spy = f.agent().getSpyLib();
        spy.add(spy.instance("JOB_" + method).onEnter(f.agent().getTracerLib().begin("job", 0))
            .include(spy.byMethod(PACKAGE + type, method)));
    }

    /** Emitted Spans of a Trace Type; child Spans are emitted on their own. */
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

    /**
     * Attributes of a Method Call by name. Those every Span gets when it begins (Trace Type, thread, and the
     * agent's on a Span of the Module) are checked here and left out of the result; anywhere else they stay in it, as
     * they would be a mistake.
     */
    protected Map<String, Object> attrs(TraceRecord r) {
        Map<String, Object> ret = new TreeMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                ret.put(f.symbols().symbolName(e.getKey()), e.getValue());
            }
        }
        if (r.hasFlag(TraceRecord.TRACE_BEGIN)) {
            assertEquals("component", f.symbols().symbolName(r.getMarker().getTraceId()), ret.remove("component"));
            assertEquals("thread.id", "" + Thread.currentThread().getId(), ret.remove("thread.id"));
            assertEquals("thread.name", Thread.currentThread().getName(), ret.remove("thread.name"));
            if (!probed.contains(name(r))) {
                assertNotNull("host.name", ret.remove("host.name"));
                assertNotNull("process.pid", ret.remove("process.pid"));
            }
        }
        return ret;
    }

    /** Names of the methods below a Method Call, depth first. */
    protected List<String> methods(TraceRecord r) {
        List<String> ret = new ArrayList<String>();
        for (int i = 0; i < r.numChildren(); i++) {
            ret.add(name(r.getChild(i)));
            ret.addAll(methods(r.getChild(i)));
        }
        return ret;
    }

    private String name(TraceRecord r) {
        String desc = f.symbols().methodDesc(r.getMid());
        String upToArgs = desc.indexOf('(') >= 0 ? desc.substring(0, desc.indexOf('(')) : desc;
        return upToArgs.substring(Math.max(upToArgs.lastIndexOf('.'), upToArgs.lastIndexOf(' ')) + 1);
    }

    /** The one call of a method below a Method Call. */
    protected TraceRecord method(TraceRecord r, String name) {
        TraceRecord found = find(r, name);
        assertNotNull(name + " in " + methods(r), found);
        return found;
    }

    private TraceRecord find(TraceRecord r, String name) {
        for (int i = 0; i < r.numChildren(); i++) {
            TraceRecord c = r.getChild(i);
            TraceRecord found = name(c).equals(name) ? c : find(c, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Attributes of the one call of a method in the {@code outer} Span. */
    protected Map<String, Object> attrs(String method) {
        return attrs(method(onlySpan("outer"), method));
    }

    protected static boolean error(TraceRecord r) {
        return r.getMarker().hasFlag(TraceMarker.ERROR_MARK);
    }

    /** The samples of a metric after a collection cycle. */
    protected List<String> samples(String metric) {
        return GaugeScrape.containing(scrape.collected(), metric + "{");
    }

    /** Warnings of the Module, without level and logger. */
    protected List<String> warnings() {
        List<String> ret = new ArrayList<String>();
        for (String l : log.lines(ZorkaLogLevel.WARN)) {
            if (l.contains("Annotation") || l.contains("annotations.")) {
                ret.add(l.substring(l.indexOf(' ', l.indexOf(' ') + 1) + 1));
            }
        }
        return ret;
    }

    /** Everything the agent logged as a warning or an error. */
    protected List<String> problems() {
        List<String> ret = new ArrayList<String>(log.lines(ZorkaLogLevel.WARN));
        ret.addAll(log.lines(ZorkaLogLevel.ERROR));
        return ret;
    }
}
