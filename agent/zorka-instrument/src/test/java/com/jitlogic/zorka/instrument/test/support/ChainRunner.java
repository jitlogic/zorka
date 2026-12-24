package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Runs the processor chains of a registered spy definition on a hand-filled record, as the agent does when an
 * instrumented method runs, without bytecode instrumentation: the ENTER chain, then the SUBMIT chain ({@link #runWithReturn}: with the RETURN chain between them), inside a
 * synthetic trace frame (so the tracer's attribute processors work). Needs the tracer on in the fixture; uses no
 * test-framework class.
 */
public final class ChainRunner {

    /** What a run left behind. */
    public static final class Result {
        private final Map<String, Object> record;
        private final Map<String, Object> traceAttrs;
        private final boolean error;

        Result(Map<String, Object> record, Map<String, Object> traceAttrs, boolean error) {
            this.record = record;
            this.traceAttrs = traceAttrs;
            this.error = error;
        }

        /** @return the record the chains ended with, or null when a processor stopped them */
        public Map<String, Object> record() {
            return record;
        }

        /** @return attributes (by name) the trace frame got; empty when the chains began no trace */
        public Map<String, Object> traceAttrs() {
            return traceAttrs;
        }

        /** @return whether the trace the chains began has the error mark */
        public boolean error() {
            return error;
        }
    }

    private ChainRunner() {
    }

    /**
     * Runs ENTER, then SUBMIT (the stages of a method that returned normally). Missing core fields of the record
     * ({@code .CTX}, {@code .STAGES} = return, {@code T} = 1 ms) are filled in, so stats processors work.
     *
     * @param fixture fixture the definition is registered in
     * @param sdef    spy definition name
     * @param args    values of the record fields the probes of the definition would fetch ({@code THIS}, {@code SQL})
     * @throws IllegalArgumentException when there is no such definition
     */
    public static Result run(InstrumentFixture fixture, String sdef, Map<String, Object> args) {
        return run(fixture, sdef, args, Spy.ON_ENTER, Spy.ON_SUBMIT);
    }

    /** As {@link #run}, with the RETURN chain between the two: for definitions that read their result there. */
    public static Result runWithReturn(InstrumentFixture fixture, String sdef, Map<String, Object> args) {
        return run(fixture, sdef, args, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
    }

    private static Result run(InstrumentFixture fixture, String sdef, Map<String, Object> args, int... stages) {
        SpyDefinition definition = fixture.sdefs().get(sdef);
        if (definition == null) {
            throw new IllegalArgumentException("No spy definition " + sdef + " in " + fixture.sdefs().keySet());
        }
        Map<String, Object> rec = new HashMap<String, Object>(args);
        if (!rec.containsKey(".CTX")) {
            rec.put(".CTX", new SpyContext(definition, "fake.Statement", "execute", "()V", Spy.AC_PUBLIC));
        }
        if (!rec.containsKey(".STAGES")) {
            rec.put(".STAGES", 1 << Spy.ON_RETURN);
        }
        if (!rec.containsKey("T")) {
            rec.put("T", 1000000L);
        }

        SymbolRegistry symbols = fixture.agent().getSymbolRegistry();
        LTraceHandler handler = ((LTracer) fixture.agent().getTracer()).getLtHandler();
        Map<String, Object> attrs = new LinkedHashMap<String, Object>();
        boolean error;
        Map<String, Object> result = rec;
        handler.traceEnter(symbols.methodId(ChainRunner.class.getName(), "run", "()V"), System.nanoTime());
        try {
            for (int stage : stages) {
                for (SpyProcessor p : definition.getProcessors(stage)) {
                    result = p.process(result);
                    if (result == null) {
                        break;
                    }
                }
                if (result == null) {
                    break;
                }
            }
            TraceRecord frame = handler.realTop();
            error = frame.hasFlag(TraceRecord.TRACE_BEGIN) && frame.getMarker().hasFlag(TraceMarker.ERROR_MARK);
            Map<Integer, Object> top = frame.getAttrs();
            if (top != null) {
                for (Map.Entry<Integer, Object> e : top.entrySet()) {
                    attrs.put(symbols.symbolName(e.getKey()), e.getValue());
                }
            }
        } finally {
            handler.traceReturn(System.nanoTime());
        }
        return new Result(result, Collections.unmodifiableMap(attrs), error);
    }
}
