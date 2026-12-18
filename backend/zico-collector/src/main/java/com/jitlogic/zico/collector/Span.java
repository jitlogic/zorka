package com.jitlogic.zico.collector;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One Span as stored: metadata of its root Method Call plus its trace data.
 *
 * @param traceId    lowercase hex
 * @param spanId     as sent; may be negative or 0 — render with {@link #hex}
 * @param parentId   0 for a root Span
 * @param tstamp     wall-clock ms of the TRACE_BEGIN
 * @param durationNs root tstop − root tstart
 * @param calls      root TRACE_END {@code calls} as sent
 * @param recs       Method Calls in the Span's trace data
 * @param errors     Method Calls there holding an exception
 * @param error      the root Method Call is in error ({@link ErrorRule})
 * @param attrs      wire order, unmodifiable; never null
 * @param exception  the root's own exception, else the first in the Span; may be null
 * @param payload    may be null (search results without payload)
 */
public record Span(String traceId, long spanId, long parentId, String traceType, long tstamp, long durationNs,
                   long calls, int recs, int errors, boolean error, String klass, String method,
                   Map<String, String> attrs, ExceptionInfo exception, SpanPayload payload) {

    // Size model (64-bit JVM, compressed oops, compact strings), tuned against JOL in SpanSizeEstimateTest:
    // the record (~104), its four strings (~40 each) and the empty attribute map;
    // a non-empty attribute map (LinkedHashMap + unmodifiable wrapper);
    // per attribute: entry (40), two strings (~40 each), table slot.
    static final long SPAN_BASE = 330;
    static final long ATTRS_BASE = 80;
    public static final long PER_ATTR = 136;
    public static final long PER_STRING = 40;
    static final long PER_EXCEPTION = 80;

    public Span {
        attrs = attrs == null || attrs.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attrs));
    }

    public boolean isRoot() {
        return parentId == 0;
    }

    /** 16 lowercase hex digits of the unsigned 64-bit value. */
    public static String hex(long id) {
        return String.format("%016x", id);
    }

    public Span withPayload(SpanPayload p) {
        return new Span(traceId, spanId, parentId, traceType, tstamp, durationNs, calls, recs, errors, error,
                klass, method, attrs, exception, p);
    }

    /** Approximate heap size in bytes, payload included; computed on each call. */
    public long sizeEstimate() {
        long n = SPAN_BASE + len(traceId) + len(traceType) + len(klass) + len(method);
        if (payload != null) {
            n += payload.sizeEstimate();
        }
        if (!attrs.isEmpty()) {
            n += ATTRS_BASE;
        }
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            n += PER_ATTR + e.getKey().length() + e.getValue().length();
        }
        if (exception != null) {
            n += exception.sizeEstimate();
        }
        return n;
    }

    private static int len(String s) {
        return s != null ? s.length() : 0;
    }
}
