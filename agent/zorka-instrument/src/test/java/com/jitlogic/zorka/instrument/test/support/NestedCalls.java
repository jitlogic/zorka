package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.SpyArgProbe;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.SpyProbe;
import com.jitlogic.zorka.core.spy.SpyReturnProbe;
import com.jitlogic.zorka.core.spy.SpyTimeProbe;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs nested calls of instrumented methods through the agent's own submitter ({@code DispatchingSubmitter}), as
 * the transformed bytecode would: each frame enters a tracer frame, submits its entry values, runs its body (which
 * may make further calls), submits its return or error values and leaves the tracer frame. So the real re-entry
 * guard decides which frame runs its processors, unlike {@link InstrumentFixture#run}, which runs one chain.
 *
 * <pre>
 * NestedCalls calls = new NestedCalls(fixture);
 * calls.call("OUTER", "a.Template", "search", new Object[]{tpl, "dc=x", "(uid=a)"},
 *     () -&gt; calls.call("INNER", "javax.naming.directory.InitialDirContext", "search", args, () -&gt; result));
 * calls.spans() ...
 * </pre>
 *
 * <p>Probe values: argument probes take {@code args[index]} (index 0 is {@code this}), time probes
 * {@code System.nanoTime()}, the return probe the body's result or, in the error stage, its exception.</p>
 */
public final class NestedCalls {

    /** The definition of the enclosing server Span of {@link #request}. */
    private static final String REQUEST = "REQUEST";

    /** A frame that began a trace: the definition, the Trace Type, its attributes, flags and trace context. */
    public static final class Span {
        public final String sdef;
        public final String type;
        public final Map<String, Object> attrs;
        public final boolean error;
        /** The Span's trace context; null when it has none. */
        public final DTraceContext context;

        Span(String sdef, String type, Map<String, Object> attrs, boolean error, DTraceContext context) {
            this.sdef = sdef;
            this.type = type;
            this.attrs = Collections.unmodifiableMap(attrs);
            this.error = error;
            this.context = context;
        }

        @Override
        public String toString() {
            return sdef + ":" + type + attrs + (error ? " error" : "");
        }
    }

    /** Body of a call. */
    public interface Body {
        Object run() throws Throwable;
    }

    private final InstrumentFixture fixture;
    private final List<Span> spans = new ArrayList<Span>();

    public NestedCalls(InstrumentFixture fixture) {
        this.fixture = fixture;
    }

    /**
     * Calls an instrumented method.
     *
     * @param sdef      name of a registered definition
     * @param className class the method belongs to
     * @param method    method name ({@code .CTX.methodName})
     * @param args      {@code this} and the arguments, by index
     * @param body      what the method does; null returns null
     * @return the body's result
     * @throws Throwable what the body throws
     */
    public Object call(String sdef, String className, String method, Object[] args, Body body) throws Throwable {
        AgentInstance agent = fixture.agent();
        SpyDefinition def = fixture.sdefs().get(sdef);
        if (def == null) {
            throw new IllegalArgumentException("No spy definition " + sdef + " in " + fixture.sdefs().keySet());
        }
        SpyContext ctx = agent.getClassTransformer().lookup(new SpyContext(def, className, method, "()V", 1));
        SymbolRegistry symbols = agent.getSymbolRegistry();
        LTraceHandler h = ((LTracer) agent.getTracer()).getLtHandler();

        h.traceEnter(symbols.methodId(className, method, "()V"), System.nanoTime());
        agent.getSubmitter().submit(Spy.ON_ENTER, ctx.getId(), SpyLib.SF_NONE,
            values(def, Spy.ON_ENTER, args, null));
        Object ret = null;
        Throwable err = null;
        try {
            ret = body != null ? body.run() : null;
        } catch (Throwable t) {
            err = t;
        }
        int stage = err == null ? Spy.ON_RETURN : Spy.ON_ERROR;
        agent.getSubmitter().submit(stage, ctx.getId(), SpyLib.SF_FLUSH, values(def, stage, args, err == null ? ret : err));

        TraceRecord top = h.realTop();
        if (top.hasFlag(TraceRecord.TRACE_BEGIN) && top.getMarker() != null) {
            Map<String, Object> attrs = new LinkedHashMap<String, Object>();
            if (top.getAttrs() != null) {
                for (Map.Entry<Integer, Object> e : top.getAttrs().entrySet()) {
                    attrs.put(symbols.symbolName(e.getKey()), e.getValue());
                }
            }
            spans.add(new Span(sdef, symbols.symbolName(top.getMarker().getTraceId()), attrs,
                top.getMarker().hasFlag(TraceMarker.ERROR_MARK), top.getMarker().getDstate()));
        }
        if (err != null) {
            h.traceError(err, System.nanoTime());
            throw err;
        }
        h.traceReturn(System.nanoTime());
        return ret;
    }

    /**
     * Runs {@code body} inside an {@code http} server Span of the definition {@code REQUEST}, as a servlet would. The
     * definition is registered by the first call, so only the tests that run requests get it.
     *
     * @param body what the request does
     * @throws Throwable what the body throws
     */
    public void request(Body body) throws Throwable {
        if (!fixture.sdefs().containsKey(REQUEST)) {
            SpyLib spy = fixture.agent().getSpyLib();
            TracerLib tracer = fixture.agent().getTracerLib();
            spy.add(spy.instrument(REQUEST)
                .onEnter(tracer.begin("http", 0), tracer.injectContext(Tracer.DFK_SERVER, null, null))
                .include(spy.byMethod("com.example.fake.Servlet", "service")));
        }
        call(REQUEST, "com.example.fake.Servlet", "service", new Object[]{null}, body);
    }

    /**
     * @param sdef name of a definition
     * @return the first finished Span of that definition
     * @throws AssertionError when no Span of it finished
     */
    public Span span(String sdef) {
        for (Span s : spans) {
            if (s.sdef.equals(sdef)) {
                return s;
            }
        }
        throw new AssertionError("no Span of " + sdef + " in " + spans);
    }

    private static Object[] values(SpyDefinition def, int stage, Object[] args, Object result) {
        List<SpyProbe> probes = def.getProbes(stage);
        Object[] vals = new Object[probes.size()];
        for (int i = 0; i < vals.length; i++) {
            SpyProbe p = probes.get(i);
            if (p instanceof SpyArgProbe) {
                int idx = ((SpyArgProbe) p).getArgIndex();
                if (idx >= args.length) {
                    throw new IllegalArgumentException(def.getName() + " fetches argument " + idx + " of "
                        + (args.length - 1));
                }
                vals[i] = args[idx];
            } else if (p instanceof SpyTimeProbe) {
                vals[i] = System.nanoTime();
            } else if (p instanceof SpyReturnProbe) {
                vals[i] = result;
            } else {
                throw new IllegalArgumentException("Unsupported probe " + p + " of " + def.getName());
            }
        }
        return vals;
    }

    /** @return the frames that began a trace, in the order they finished */
    public List<Span> spans() {
        return Collections.unmodifiableList(spans);
    }

    /** Forgets the Spans seen so far. */
    public void clear() {
        spans.clear();
    }
}
