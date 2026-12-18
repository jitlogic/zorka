package com.jitlogic.zico.testkit;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One Method Call of a trace tree, independent of the encoder. Fluent and reusable: setters change this call and
 * return it; encoding never changes it.
 */
public final class Call {

    private final String className;
    private final String method;
    private final String signature;
    private long offsetNs;
    private long durationNs;
    private Long calls;
    private boolean begin;
    private String traceType;
    private long tstampMs;
    private String traceId;
    private Long spanId;
    private long parentId;
    private boolean error;
    private Integer flags;
    private final List<Map.Entry<String, Object>> attrs = new ArrayList<>();
    private final List<Call> children = new ArrayList<>();
    private ExceptionSpec exception;
    private final List<RawEvents> raw = new ArrayList<>();
    private final List<RawEvents> rawEnd = new ArrayList<>();

    private Call(String className, String method, String signature) {
        this.className = Objects.requireNonNull(className, "className");
        this.method = Objects.requireNonNull(method, "method");
        this.signature = Objects.requireNonNull(signature, "signature");
    }

    public static Call of(String className, String method, String signature) {
        return new Call(className, method, signature);
    }

    /**
     * Start relative to the parent's start (root: relative to {@link TraceBuilder#NANO_BASE}) and duration, in ns.
     */
    public Call at(long offsetNs, long durationNs) {
        this.offsetNs = offsetNs;
        this.durationNs = durationNs;
        return this;
    }

    /** TRACE_END {@code calls}; default 1 + the children's calls. */
    public Call calls(long n) {
        this.calls = n;
        return this;
    }

    /** This call starts a Span (TRACE_BEGIN). */
    public Call begin(String traceType, long tstampMs) {
        this.begin = true;
        this.traceType = Objects.requireNonNull(traceType, "traceType");
        this.tstampMs = tstampMs;
        return this;
    }

    /** {@code X-Zorka-Trace-ID} (32 hex expected, not validated); honoured on the root call only. */
    public Call traceId(String hex32) {
        this.traceId = hex32;
        return this;
    }

    /** Span id; must not be 0. Default: drawn from the builder's random generator. */
    public Call spanId(long spanId) {
        if (spanId == 0) {
            throw new IllegalArgumentException("spanId must not be 0");
        }
        this.spanId = spanId;
        return this;
    }

    /** Parent Span id; 0 (default) omits it. */
    public Call parentId(long parentId) {
        this.parentId = parentId;
        return this;
    }

    /** Adds {@link TraceFlags#ERROR_MARK} to the default Span flags; requires {@link #begin}. */
    public Call error() {
        this.error = true;
        return this;
    }

    /** Exact TRACE_END flags of this call; on a {@link #begin} call these are the Span's flags. */
    public Call flags(int flags) {
        this.flags = flags;
        return this;
    }

    /**
     * Attribute in the Local Tracer form (string value; {@code null} becomes {@code "null"}, as the agent's
     * {@code ""+value}). Order kept, duplicates allowed.
     */
    public Call attr(String key, String value) {
        return attr(key, (Object) String.valueOf(value));
    }

    /** Attribute with a typed value (written with {@code CborDataWriter.writeObj}). */
    public Call attr(String key, Object value) {
        attrs.add(new AbstractMap.SimpleImmutableEntry<>(Objects.requireNonNull(key, "key"), value));
        return this;
    }

    public Call child(Call... calls) {
        for (Call c : calls) {
            children.add(Objects.requireNonNull(c, "child"));
        }
        return this;
    }

    public Call exception(ExceptionSpec exception) {
        this.exception = exception;
        return this;
    }

    public Call raw(RawEvents events) {
        raw.add(Objects.requireNonNull(events, "events"));
        return this;
    }

    /**
     * Like {@link #raw}, but written after the call's children, before its TRACE_END: where the agent writes the
     * exception a call ends with, so it can name a child's exception as its cause.
     */
    public Call rawEnd(RawEvents events) {
        rawEnd.add(Objects.requireNonNull(events, "events"));
        return this;
    }

    String className() {
        return className;
    }

    String method() {
        return method;
    }

    String signature() {
        return signature;
    }

    long offsetNs() {
        return offsetNs;
    }

    long durationNs() {
        return durationNs;
    }

    long effectiveCalls() {
        if (calls != null) {
            return calls;
        }
        long n = 1;
        for (Call c : children) {
            n += c.effectiveCalls();
        }
        return n;
    }

    boolean isBegin() {
        return begin;
    }

    String traceType() {
        return traceType;
    }

    long tstampMs() {
        return tstampMs;
    }

    String traceId() {
        return traceId;
    }

    Long spanId() {
        return spanId;
    }

    long parentId() {
        return parentId;
    }

    boolean isError() {
        return error;
    }

    Integer flags() {
        return flags;
    }

    List<Map.Entry<String, Object>> attrs() {
        return Collections.unmodifiableList(attrs);
    }

    List<Call> children() {
        return Collections.unmodifiableList(children);
    }

    ExceptionSpec exception() {
        return exception;
    }

    List<RawEvents> raw() {
        return Collections.unmodifiableList(raw);
    }

    List<RawEvents> rawEnd() {
        return Collections.unmodifiableList(rawEnd);
    }
}
