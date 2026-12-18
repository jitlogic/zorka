package com.jitlogic.zico.store.files;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;

/**
 * The filters of one {@link SpanQuery}, prepared once. A copy of the memory Store's matcher (the reference; the
 * Store contract test keeps both equal), plus the Trace ID filter, which the memory Store applies by index.
 */
final class SpanFilter {

    private final String traceId;
    private final Long spanId;
    private final boolean rootsOnly;
    private final boolean errorsOnly;
    private final long minDurationNs;
    private final long fromMs;
    private final long toMs;
    private final Map<String, String> attrs;
    private final String text;

    SpanFilter(SpanQuery q) {
        traceId = q.traceId();
        spanId = q.spanId();
        rootsOnly = q.rootsOnly();
        errorsOnly = q.errorsOnly();
        minDurationNs = q.minDurationNs();
        fromMs = q.from() != null ? ceilMillis(q.from()) : Long.MIN_VALUE;
        toMs = q.to() != null ? ceilMillis(q.to()) : Long.MAX_VALUE;
        attrs = q.attrs();
        text = q.text() != null && !q.text().isEmpty() ? q.text().toLowerCase(Locale.ROOT) : null;
    }

    boolean test(Span s) {
        if (traceId != null && !traceId.equals(s.traceId())) {
            return false;
        }
        if (spanId != null && s.spanId() != spanId) {
            return false;
        }
        if (rootsOnly && !s.isRoot()) {
            return false;
        }
        if (errorsOnly && !s.error()) {
            return false;
        }
        if (s.durationNs() < minDurationNs) {
            return false;
        }
        if (s.tstamp() < fromMs || s.tstamp() >= toMs) {
            return false;
        }
        for (Map.Entry<String, String> a : attrs.entrySet()) {
            if (!a.getValue().equals(s.attrs().get(a.getKey()))) {
                return false;
            }
        }
        return text == null || textMatches(s);
    }

    private boolean textMatches(Span s) {
        String name = (s.klass() != null ? s.klass() : "") + "." + (s.method() != null ? s.method() : "");
        if (name.toLowerCase(Locale.ROOT).contains(text)) {
            return true;
        }
        for (Map.Entry<String, String> a : s.attrs().entrySet()) {
            if (a.getKey().toLowerCase(Locale.ROOT).contains(text)
                    || a.getValue().toLowerCase(Locale.ROOT).contains(text)) {
                return true;
            }
        }
        return false;
    }

    /** Epoch ms, a sub-millisecond part rounded up: {@code from <= tstamp < to} then holds for the Instant. */
    private static long ceilMillis(Instant t) {
        try {
            return Math.multiplyExact(t.getEpochSecond(), 1000L) + (t.getNano() + 999_999) / 1_000_000;
        } catch (ArithmeticException e) {
            return t.getEpochSecond() < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
    }
}
