package com.jitlogic.zico.collector;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;

/**
 * Search criteria of {@link TraceStore#search}; every given filter must match (AND).
 *
 * <ul>
 * <li>{@code traceId}: exact (stored lowercase; lowercased here);</li>
 * <li>{@code spanId}: exact;</li>
 * <li>{@code rootsOnly}: {@code parentId == 0};</li>
 * <li>{@code errorsOnly}: {@link Span#error()};</li>
 * <li>{@code minDurationNs}: {@code durationNs >= minDurationNs};</li>
 * <li>{@code from}/{@code to}: {@code from <= tstamp < to} (epoch ms), either bound optional;</li>
 * <li>{@code text}: case-insensitive ({@link Locale#ROOT}) substring of {@code klass + "." + method}, of any
 * attribute key or of any attribute value — nothing else;</li>
 * <li>{@code attrs}: every pair equal (a missing attribute does not match);</li>
 * <li>{@code withPayload}: results carry their payload (default: {@code payload == null});</li>
 * <li>{@code limit} 1–10000 (default 50), {@code offset} ≥ 0 (default 0).</li>
 * </ul>
 */
public record SpanQuery(String traceId, Long spanId, boolean rootsOnly, boolean errorsOnly, long minDurationNs,
                        Instant from, Instant to, String text, Map<String, String> attrs, boolean withPayload,
                        int limit, int offset) {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 10_000;

    public SpanQuery {
        checkLimit(limit);
        checkOffset(offset);
        traceId = traceId != null ? traceId.toLowerCase(Locale.ROOT) : null;
        attrs = attrs != null ? Map.copyOf(attrs) : Map.of();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        Builder b = new Builder();
        b.traceId = traceId;
        b.spanId = spanId;
        b.rootsOnly = rootsOnly;
        b.errorsOnly = errorsOnly;
        b.minDurationNs = minDurationNs;
        b.from = from;
        b.to = to;
        b.text = text;
        b.attrs = attrs;
        b.withPayload = withPayload;
        b.limit = limit;
        b.offset = offset;
        return b;
    }

    private static int checkLimit(int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be 1-" + MAX_LIMIT + ": " + limit);
        }
        return limit;
    }

    private static int checkOffset(int offset) {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        return offset;
    }

    public static final class Builder {
        private String traceId;
        private Long spanId;
        private boolean rootsOnly;
        private boolean errorsOnly;
        private long minDurationNs;
        private Instant from;
        private Instant to;
        private String text;
        private Map<String, String> attrs;
        private boolean withPayload;
        private int limit = DEFAULT_LIMIT;
        private int offset;

        private Builder() {
        }

        public Builder traceId(String traceId) {
            this.traceId = traceId;
            return this;
        }

        public Builder spanId(Long spanId) {
            this.spanId = spanId;
            return this;
        }

        public Builder rootsOnly(boolean rootsOnly) {
            this.rootsOnly = rootsOnly;
            return this;
        }

        public Builder errorsOnly(boolean errorsOnly) {
            this.errorsOnly = errorsOnly;
            return this;
        }

        public Builder minDurationNs(long minDurationNs) {
            this.minDurationNs = minDurationNs;
            return this;
        }

        public Builder from(Instant from) {
            this.from = from;
            return this;
        }

        public Builder to(Instant to) {
            this.to = to;
            return this;
        }

        public Builder text(String text) {
            this.text = text;
            return this;
        }

        public Builder attrs(Map<String, String> attrs) {
            this.attrs = attrs;
            return this;
        }

        public Builder withPayload(boolean withPayload) {
            this.withPayload = withPayload;
            return this;
        }

        /** @throws IllegalArgumentException outside 1–10000 */
        public Builder limit(int limit) {
            this.limit = checkLimit(limit);
            return this;
        }

        /** @throws IllegalArgumentException if negative */
        public Builder offset(int offset) {
            this.offset = checkOffset(offset);
            return this;
        }

        public SpanQuery build() {
            return new SpanQuery(traceId, spanId, rootsOnly, errorsOnly, minDurationNs, from, to, text, attrs,
                    withPayload, limit, offset);
        }
    }
}
