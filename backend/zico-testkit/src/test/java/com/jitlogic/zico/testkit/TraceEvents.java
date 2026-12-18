package com.jitlogic.zico.testkit;

import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Test decoder: runs agd/trc payloads through zorka-common {@link TraceDataReader} and renders every event as a
 * readable string, Symbol and method ids replaced by their names. Timestamps (tstart/tstop) are relative to the
 * first TRACE_START of the decode.
 */
final class TraceEvents implements TraceDataProcessor {

    private final Map<Integer, String> symbols = new HashMap<>();
    private final Map<Integer, String> methods = new HashMap<>();
    private final Set<Integer> symbolIds = new LinkedHashSet<>();
    private final Set<Integer> methodIds = new LinkedHashSet<>();
    private final List<String> events = new ArrayList<>();
    private Long base;

    private TraceEvents() {
    }

    /** Decodes the payloads in order through one processor (Symbols defined in agd resolve ids in trc). */
    static TraceEvents of(byte[]... payloads) {
        TraceEvents te = new TraceEvents();
        for (byte[] p : payloads) {
            new TraceDataReader(new CborDataReader(p), te).run();
        }
        return te;
    }

    static List<String> decode(byte[]... payloads) {
        return of(payloads).events();
    }

    List<String> events() {
        return events;
    }

    /** Raw ids of all STRING_DEFs, in order of definition. */
    Set<Integer> symbolIds() {
        return symbolIds;
    }

    /** Raw ids of all METHOD_DEFs, in order of definition. */
    Set<Integer> methodIds() {
        return methodIds;
    }

    private String sym(int id) {
        String s = symbols.get(id);
        return s != null ? s : "?" + id;
    }

    private static String value(Object v) {
        return v instanceof String s ? s : v + ":" + (v == null ? "null" : v.getClass().getSimpleName());
    }

    @Override
    public void stringRef(int symbolId, String symbol) {
        symbols.put(symbolId, symbol);
        symbolIds.add(symbolId);
        events.add("STRING " + symbol);
    }

    @Override
    public void methodRef(int symbolId, int classId, int methodId, int signatureId) {
        String name = sym(classId) + "." + sym(methodId) + sym(signatureId);
        methods.put(symbolId, name);
        methodIds.add(symbolId);
        events.add("METHOD " + name);
    }

    @Override
    public void traceStart(int pos, long tstart, int methodId) {
        if (base == null) {
            base = tstart;
        }
        String m = methods.get(methodId);
        events.add("START " + (m != null ? m : "?" + methodId) + " +" + (tstart - base));
    }

    @Override
    public void traceEnd(int pos, long tstop, long calls, int flags) {
        events.add("END +" + (tstop - (base != null ? base : 0)) + " calls=" + calls
                + " flags=0x" + Integer.toHexString(flags));
    }

    @Override
    public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) {
        events.add("BEGIN " + tstamp + " " + sym(ttypeId) + " span=" + spanId + " parent=" + parentId);
    }

    @Override
    public void traceAttr(int attrId, Object attrVal) {
        events.add("ATTR " + sym(attrId) + "=" + value(attrVal));
    }

    @Override
    public void traceAttr(int ttypeId, int attrId, Object attrVal) {
        events.add("ATTR3 " + sym(ttypeId) + " " + sym(attrId) + "=" + value(attrVal));
    }

    @Override
    public void exception(long excId, int classId, String message, long cause, List<int[]> stackTrace,
            Map<Integer, Object> attrs) {
        List<String> frames = new ArrayList<>();
        for (int[] f : stackTrace) {
            frames.add(sym(f[0]) + "." + sym(f[1]) + "(" + sym(f[2]) + ":" + f[3] + ")");
        }
        events.add("EXC " + excId + " " + sym(classId) + " \"" + message + "\" cause=" + cause + " " + frames);
    }

    @Override
    public void exceptionRef(long excId) {
        events.add("EXCREF " + excId);
    }
}
