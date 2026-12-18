package com.jitlogic.zico.collector;

import java.util.Arrays;
import java.util.Objects;

/**
 * A Span's trace data as received, both arrays gzipped and owned by the Span (not copied).
 *
 * @param traceData  the Span's CBOR bytes, from its TRACE_START tag to the end of its TRACE_END
 * @param symbolData STRING_DEF and METHOD_DEF records of the Symbols and methods {@code traceData} uses
 */
public record CborPayload(byte[] traceData, byte[] symbolData) implements SpanPayload {

    /** Record header plus two array headers (compressed oops). */
    static final long BASE_SIZE = 16 + 2 * 16;

    public CborPayload {
        Objects.requireNonNull(traceData, "traceData");
        Objects.requireNonNull(symbolData, "symbolData");
    }

    @Override
    public long sizeEstimate() {
        return BASE_SIZE + traceData.length + symbolData.length;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CborPayload other
                && Arrays.equals(traceData, other.traceData)
                && Arrays.equals(symbolData, other.symbolData);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(traceData) + Arrays.hashCode(symbolData);
    }

    @Override
    public String toString() {
        return "CborPayload[traceData=" + traceData.length + " bytes, symbolData=" + symbolData.length + " bytes]";
    }
}
