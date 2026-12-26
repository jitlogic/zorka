package com.jitlogic.zico.console;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanQuery;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * The readable search query string of the console and the JSON API, e.g. {@code err=1&min=500ms&a.component=db}.
 *
 * <p>Parameters: {@code trace}, {@code span}, {@code roots=1}, {@code err=1}, {@code min}, {@code since},
 * {@code from}, {@code to}, {@code q}, {@code a.<key>}, {@code limit}, {@code offset}. Empty values count as absent,
 * unknown parameters are ignored and a repeated parameter takes its last value. {@link #toQueryString()} writes the
 * canonical form, which {@link #parse} reads back to an equal value.
 *
 * @param traceId     lowercase hex, 16 or 32 digits
 * @param spanId      unsigned 64-bit value
 * @param minDuration null when absent; zero counts as absent; whole microseconds
 * @param since       relative range {@code now - since ..}; never together with {@code from}/{@code to}; whole
 *                    microseconds, zero counts as absent
 * @param attrs       attribute equality filters, sorted by key, without empty keys or values; never null
 * @param limit       1–{@value #MAX_LIMIT}; null = the caller's default page size
 * @param offset      0 or more; a negative value counts as 0
 */
public record SpanQueryParams(String traceId, Long spanId, boolean rootsOnly, boolean errorsOnly,
                              Duration minDuration, Duration since, Instant from, Instant to, String text,
                              SortedMap<String, String> attrs, Integer limit, int offset) {

    public static final int MAX_LIMIT = 1000;
    public static final String ATTR_PREFIX = "a.";
    public static final SpanQueryParams EMPTY =
            new SpanQueryParams(null, null, false, false, null, null, null, null, null, null, null, 0);

    private static final Pattern TRACE_ID = Pattern.compile("[0-9a-fA-F]{16}|[0-9a-fA-F]{32}");
    private static final Pattern SPAN_ID = Pattern.compile("[0-9a-fA-F]{1,16}");
    /** Punctuation a query parameter may carry as it is. */
    private static final String UNENCODED = "-._~!$'()*,;:@/?";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Normalises what {@link #parse} would read differently from {@link #toQueryString()}, so the two stay inverse:
     * empty text, attribute keys and values become absent, durations are cut to whole microseconds and then a zero
     * {@code min} or {@code since} is absent, a negative {@code offset} becomes 0.
     *
     * @throws IllegalArgumentException for a value {@link #parse} rejects: a malformed {@code traceId}, a negative
     *                                  duration, a {@code limit} outside 1–{@value #MAX_LIMIT}
     */
    public SpanQueryParams {
        if (traceId != null && !TRACE_ID.matcher(traceId).matches()) {
            throw new IllegalArgumentException("invalid trace ID '" + traceId + "'");
        }
        traceId = traceId != null ? traceId.toLowerCase(Locale.ROOT) : null;
        minDuration = micros("minDuration", minDuration);
        since = micros("since", since);
        text = text != null && text.isEmpty() ? null : text;
        SortedMap<String, String> a = new TreeMap<>();
        if (attrs != null) {
            attrs.forEach((k, v) -> {
                if (k != null && !k.isEmpty() && v != null && !v.isEmpty()) {
                    a.put(k, v);
                }
            });
        }
        attrs = a.isEmpty() ? Collections.emptySortedMap() : Collections.unmodifiableSortedMap(a);
        if (limit != null && (limit < 1 || limit > MAX_LIMIT)) {
            throw new IllegalArgumentException("limit must be 1-" + MAX_LIMIT + ", got " + limit);
        }
        offset = Math.max(offset, 0);
    }

    /** Whole microseconds (the smallest unit of the query string); zero is absent. */
    private static Duration micros(String name, Duration d) {
        if (d == null) {
            return null;
        }
        if (d.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative, got " + d);
        }
        Duration t = d.truncatedTo(ChronoUnit.MICROS);
        return t.isZero() ? null : t;
    }

    /**
     * Reads request parameters (already URL-decoded).
     *
     * @throws InvalidQueryParamException naming the first invalid parameter
     */
    public static SpanQueryParams parse(Map<String, List<String>> params) {
        String traceId = traceIdParam("trace", last(params, "trace"));
        String span = last(params, "span");
        Long spanId = span != null ? spanIdParam("span", span) : null;
        boolean roots = flag(params, "roots");
        boolean err = flag(params, "err");
        Duration min = durationParam(params, "min");
        Duration since = durationParam(params, "since");
        Instant from = instantParam(params, "from");
        Instant to = instantParam(params, "to");
        if (since != null) {
            if (since.isZero()) {
                throw new InvalidQueryParamException("since", "must be greater than 0");
            }
            if (from != null || to != null) {
                throw new InvalidQueryParamException("since", "cannot be combined with from or to");
            }
        }
        String text = last(params, "q");
        SortedMap<String, String> attrs = new TreeMap<>();
        for (String key : params.keySet()) {
            if (key.startsWith(ATTR_PREFIX) && key.length() > ATTR_PREFIX.length()) {
                String v = last(params, key);
                if (v != null) {
                    attrs.put(key.substring(ATTR_PREFIX.length()), v);
                }
            }
        }
        String limit = last(params, "limit");
        Integer lim = limit != null ? intParam("limit", limit, 1, MAX_LIMIT) : null;
        String offset = last(params, "offset");
        int off = offset != null ? intParam("offset", offset, 0, Integer.MAX_VALUE) : 0;
        return new SpanQueryParams(traceId, spanId, roots, err, min, since, from, to, text, attrs, lim, off);
    }

    /**
     * A Trace ID parameter: 16 or 32 hex digits, lower-cased; null stays null.
     *
     * @throws InvalidQueryParamException otherwise
     */
    public static String traceIdParam(String param, String value) {
        if (value == null) {
            return null;
        }
        if (!TRACE_ID.matcher(value).matches()) {
            throw new InvalidQueryParamException(param, "invalid trace ID '" + value + "'");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    /**
     * A Span ID parameter: 1–16 hex digits, read as an unsigned 64-bit value.
     *
     * @throws InvalidQueryParamException otherwise
     */
    public static long spanIdParam(String param, String value) {
        if (value == null || !SPAN_ID.matcher(value).matches()) {
            throw new InvalidQueryParamException(param, "invalid span ID '" + value + "'");
        }
        return Long.parseUnsignedLong(value, 16);
    }

    /**
     * An integer parameter within {@code min..max}.
     *
     * @throws InvalidQueryParamException otherwise
     */
    public static int intParam(String param, String value, int min, int max) {
        try {
            int n = Integer.parseInt(value);
            if (n >= min && n <= max) {
                return n;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        String range = max == Integer.MAX_VALUE ? "an integer >= " + min : "an integer " + min + "-" + max;
        throw new InvalidQueryParamException(param, "must be " + range + ", got '" + value + "'");
    }

    private static String last(Map<String, List<String>> params, String key) {
        List<String> values = params.get(key);
        if (values == null || values.isEmpty()) {
            return null;
        }
        String v = values.get(values.size() - 1);
        return v == null || v.isEmpty() ? null : v;
    }

    private static boolean flag(Map<String, List<String>> params, String key) {
        String v = last(params, key);
        if (v == null) {
            return false;
        }
        if (!v.equals("1")) {
            throw new InvalidQueryParamException(key, "must be 1, got '" + v + "'");
        }
        return true;
    }

    private static Duration durationParam(Map<String, List<String>> params, String key) {
        String v = last(params, key);
        if (v == null) {
            return null;
        }
        try {
            return Durations.parse(v);
        } catch (IllegalArgumentException e) {
            throw new InvalidQueryParamException(key, e.getMessage());
        }
    }

    private static Instant instantParam(Map<String, List<String>> params, String key) {
        String v = last(params, key);
        if (v == null) {
            return null;
        }
        try {
            return Instant.parse(v);
        } catch (DateTimeParseException e) {
            try {
                return OffsetDateTime.parse(v).toInstant();
            } catch (DateTimeParseException e2) {
                throw new InvalidQueryParamException(key, "invalid time '" + v + "' (ISO-8601 expected)");
            }
        }
    }

    /** The canonical query string, without {@code ?}; empty when nothing is set. */
    public String toQueryString() {
        StringJoiner out = new StringJoiner("&");
        put(out, "trace", traceId);
        put(out, "span", spanId != null ? Span.hex(spanId) : null);
        put(out, "roots", rootsOnly ? "1" : null);
        put(out, "err", errorsOnly ? "1" : null);
        put(out, "min", minDuration != null ? Durations.text(minDuration) : null);
        put(out, "since", since != null ? Durations.text(since) : null);
        put(out, "from", from != null ? from.toString() : null);
        put(out, "to", to != null ? to.toString() : null);
        put(out, "q", text);
        for (Map.Entry<String, String> a : attrs.entrySet()) {
            put(out, ATTR_PREFIX + a.getKey(), a.getValue());
        }
        put(out, "limit", limit != null ? limit.toString() : null);
        put(out, "offset", offset != 0 ? Integer.toString(offset) : null);
        return out.toString();
    }

    private static void put(StringJoiner out, String key, String value) {
        if (value != null && !value.isEmpty()) {
            out.add(encode(key) + "=" + encode(value));
        }
    }

    /**
     * A key or value of the query string: ASCII letters, digits and {@value #UNENCODED} stay, every other byte of its
     * UTF-8 form is {@code %XX}. So {@code &}, {@code =} and {@code +} are encoded; a servlet container would read a raw
     * {@code +} as a space. A string with nothing to encode is returned as it is.
     */
    private static String encode(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length);
        boolean encoded = false;
        for (byte b : bytes) {
            char c = (char) (b & 0xff);
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || UNENCODED.indexOf(c) >= 0) {
                out.append(c);
            } else {
                out.append('%').append(HEX[c >> 4]).append(HEX[c & 0xf]);
                encoded = true;
            }
        }
        return encoded ? out.toString() : s;
    }

    /** With {@code since} pinned to {@code from = now - since}, {@code to = now}; unchanged without {@code since}. */
    public SpanQueryParams resolved(Clock clock) {
        if (since == null) {
            return this;
        }
        Instant now = clock.instant();
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, null, now.minus(since), now,
                text, attrs, limit, offset);
    }

    /**
     * The Store query, without payload; {@code since} becomes {@code from = now - since} with {@code to} open.
     *
     * @param defaultLimit page size when {@link #limit} is null
     */
    public SpanQuery toQuery(Clock clock, int defaultLimit) {
        Instant f = since != null ? clock.instant().minus(since) : from;
        return SpanQuery.builder()
                .traceId(traceId)
                .spanId(spanId)
                .rootsOnly(rootsOnly)
                .errorsOnly(errorsOnly)
                .minDurationNs(minDuration != null ? minDuration.toNanos() : 0)
                .from(f)
                .to(to)
                .text(text)
                .attrs(attrs)
                .limit(limit != null ? limit : defaultLimit)
                .offset(offset)
                .build();
    }

    // --- immutable helpers

    public SpanQueryParams withTraceId(String v) {
        return new SpanQueryParams(v, spanId, rootsOnly, errorsOnly, minDuration, since, from, to, text, attrs,
                limit, offset);
    }

    public SpanQueryParams withoutTraceId() {
        return withTraceId(null);
    }

    public SpanQueryParams withSpanId(Long v) {
        return new SpanQueryParams(traceId, v, rootsOnly, errorsOnly, minDuration, since, from, to, text, attrs,
                limit, offset);
    }

    public SpanQueryParams withoutSpanId() {
        return withSpanId(null);
    }

    public SpanQueryParams withRootsOnly(boolean v) {
        return new SpanQueryParams(traceId, spanId, v, errorsOnly, minDuration, since, from, to, text, attrs,
                limit, offset);
    }

    public SpanQueryParams withoutRootsOnly() {
        return withRootsOnly(false);
    }

    public SpanQueryParams withErrorsOnly(boolean v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, v, minDuration, since, from, to, text, attrs,
                limit, offset);
    }

    public SpanQueryParams withoutErrorsOnly() {
        return withErrorsOnly(false);
    }

    public SpanQueryParams withMinDuration(Duration v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, v, since, from, to, text, attrs,
                limit, offset);
    }

    public SpanQueryParams withoutMinDuration() {
        return withMinDuration(null);
    }

    /** Sets the relative range and drops {@code from}/{@code to}. */
    public SpanQueryParams withSince(Duration v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, v,
                v != null ? null : from, v != null ? null : to, text, attrs, limit, offset);
    }

    public SpanQueryParams withoutSince() {
        return withSince(null);
    }

    /** Sets the range start and drops {@code since}. */
    public SpanQueryParams withFrom(Instant v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, v != null ? null : since,
                v, to, text, attrs, limit, offset);
    }

    public SpanQueryParams withoutFrom() {
        return withFrom(null);
    }

    /** Sets the range end and drops {@code since}. */
    public SpanQueryParams withTo(Instant v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, v != null ? null : since,
                from, v, text, attrs, limit, offset);
    }

    public SpanQueryParams withoutTo() {
        return withTo(null);
    }

    public SpanQueryParams withText(String v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, since, from, to, v, attrs,
                limit, offset);
    }

    public SpanQueryParams withoutText() {
        return withText(null);
    }

    public SpanQueryParams withAttr(String key, String value) {
        SortedMap<String, String> a = new TreeMap<>(attrs);
        a.put(key, value);
        return withAttrs(a);
    }

    public SpanQueryParams withoutAttr(String key) {
        SortedMap<String, String> a = new TreeMap<>(attrs);
        a.remove(key);
        return withAttrs(a);
    }

    public SpanQueryParams withAttrs(SortedMap<String, String> v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, since, from, to, text, v,
                limit, offset);
    }

    public SpanQueryParams withoutAttrs() {
        return withAttrs(null);
    }

    public SpanQueryParams withLimit(Integer v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, since, from, to, text, attrs,
                v, offset);
    }

    public SpanQueryParams withoutLimit() {
        return withLimit(null);
    }

    public SpanQueryParams withOffset(int v) {
        return new SpanQueryParams(traceId, spanId, rootsOnly, errorsOnly, minDuration, since, from, to, text, attrs,
                limit, v);
    }

    public SpanQueryParams withoutOffset() {
        return withOffset(0);
    }
}
