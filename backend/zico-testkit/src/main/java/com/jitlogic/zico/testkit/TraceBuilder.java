package com.jitlogic.zico.testkit;

import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Encodes {@link Call} trees exactly as the Local Tracer of agent 2.0.3 does ({@code LTraceHttpOutput}), keeping
 * the state of one Agent Session: which Symbols and methods were already sent. Symbol ids start at 100 and stay
 * stable for the builder's life; method ids start at 1 and restart after {@link #reset()}. Not thread-safe.
 */
public final class TraceBuilder {

    /** Agent nanoTime of a root call's start at offset 0. */
    public static final long NANO_BASE = 1_000_000_000_000L;

    private static final int FIRST_SYMBOL_ID = 100;

    private record MethodKey(int classId, int methodId, int signatureId) {
    }

    private final Random random;
    private final Map<String, Integer> symbolIds = new HashMap<>();
    private final BitSet sent = new BitSet();
    private final Map<MethodKey, Integer> methodIds = new HashMap<>();
    private int nextSymbolId = FIRST_SYMBOL_ID;
    private int lastMethodId;

    // State of the encode in progress.
    private TraceDataWriter agd;
    private TraceDataWriter trc;
    private int exceptions;
    private List<Long> spanIds;

    public TraceBuilder() {
        this(1);
    }

    /** Default span and trace ids come from {@code new Random(seed)}: the same seed gives the same bytes. */
    public TraceBuilder(long seed) {
        this.random = new Random(seed);
    }

    /**
     * Encodes one trace. The root must {@link Call#begin begin} a Span.
     *
     * Symbols and methods count as sent only when this returns: an encode that throws leaves the session state as
     * it was (default ids already drawn stay drawn).
     *
     * @throws IllegalArgumentException if the root has no {@code begin}, a nested call has a {@code traceId}, or a
     *                                  call without {@code begin} has {@code error()}
     */
    public Submission encode(Call root) {
        if (!root.isBegin()) {
            throw new IllegalArgumentException("root call must begin a Span");
        }
        validate(root, true);

        CborDataWriter agdOut = new CborDataWriter(512, 512);
        CborDataWriter trcOut = new CborDataWriter(512, 512);
        agd = new TraceDataWriter(agdOut);
        trc = new TraceDataWriter(trcOut);
        exceptions = 0;
        spanIds = new ArrayList<>();
        // A failure while writing (e.g. a throwing RawEvents) discards the agd bytes, so it must not keep the
        // Symbols and methods they would have defined.
        BitSet sentBefore = (BitSet) sent.clone();
        Map<MethodKey, Integer> methodIdsBefore = new HashMap<>(methodIds);
        int lastMethodIdBefore = lastMethodId;
        try {
            write(root, NANO_BASE + root.offsetNs(), 0);
            String traceId = root.traceId() != null
                    ? root.traceId()
                    : String.format("%016x%016x", random.nextLong(), random.nextLong());
            return new Submission(agdOut.toByteArray(), trcOut.toByteArray(), traceId, spanIds);
        } catch (RuntimeException | Error e) {
            sent.clear();
            sent.or(sentBefore);
            methodIds.clear();
            methodIds.putAll(methodIdsBefore);
            lastMethodId = lastMethodIdBefore;
            throw e;
        } finally {
            agd = null;
            trc = null;
            spanIds = null;
        }
    }

    /** Forgets which Symbols and methods were sent (method ids restart at 1), as the agent's {@code resetState()}. */
    public void reset() {
        sent.clear();
        methodIds.clear();
        lastMethodId = 0;
    }

    private static void validate(Call call, boolean root) {
        if (!root && call.traceId() != null) {
            throw new IllegalArgumentException("traceId is honoured on the root call only: " + name(call));
        }
        if (call.isError() && !call.isBegin()) {
            throw new IllegalArgumentException("error() needs begin(): " + name(call));
        }
        for (Call c : call.children()) {
            validate(c, false);
        }
    }

    private static String name(Call call) {
        return call.className() + "." + call.method() + call.signature();
    }

    private void write(Call call, long tstart, int inheritedFlags) {
        trc.traceStart(0, tstart, methodId(call));

        int flags;      // this call's TRACE_END flags
        int spanFlags;  // the flags its descendants inherit: those of the nearest enclosing Span
        if (call.isBegin()) {
            long spanId = call.spanId() != null ? call.spanId() : drawSpanId();
            spanIds.add(spanId);
            trc.traceBegin(call.tstampMs(), symbol(call.traceType()), spanId, call.parentId());
            if (call.flags() != null) {
                flags = call.flags();
            } else {
                flags = TraceFlags.DEFAULT
                        | (call.isError() || call.exception() != null ? TraceFlags.ERROR_MARK : 0);
            }
            spanFlags = flags;
        } else {
            flags = call.flags() != null ? call.flags() : inheritedFlags;
            spanFlags = inheritedFlags;
        }

        for (Map.Entry<String, Object> a : call.attrs()) {
            trc.traceAttr(symbol(a.getKey()), a.getValue());
        }

        for (RawEvents r : call.raw()) {
            r.write(trc, this::symbol);
        }

        for (Call c : call.children()) {
            write(c, tstart + c.offsetNs(), spanFlags);
        }

        for (RawEvents r : call.rawEnd()) {
            r.write(trc, this::symbol);
        }

        ExceptionSpec ex = call.exception();
        if (ex != null) {
            List<int[]> stack = new ArrayList<>(ex.frames().size());
            for (ExceptionSpec.Frame f : ex.frames()) {
                stack.add(new int[] {symbol(f.className()), symbol(f.method()), symbol(f.file()), f.line()});
            }
            trc.exception(++exceptions, symbol(ex.className()), String.valueOf(ex.message()), 0, stack, null);
        }

        trc.traceEnd(0, tstart + call.durationNs(), call.effectiveCalls(), flags);
    }

    private long drawSpanId() {
        long id;
        do {
            id = random.nextLong();
        } while (id == 0);
        return id;
    }

    private int symbol(String s) {
        Integer id = symbolIds.get(s);
        if (id == null) {
            id = nextSymbolId++;
            symbolIds.put(s, id);
        }
        if (!sent.get(id)) {
            agd.stringRef(id, s);
            sent.set(id);
        }
        return id;
    }

    private int methodId(Call call) {
        MethodKey key = new MethodKey(symbol(call.className()), symbol(call.method()), symbol(call.signature()));
        Integer mid = methodIds.get(key);
        if (mid == null) {
            mid = ++lastMethodId;
            methodIds.put(key, mid);
            agd.methodRef(mid, key.classId(), key.methodId(), key.signatureId());
        }
        return mid;
    }
}
