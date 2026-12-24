package com.jitlogic.zico.testkit;

/** TRACE_END flag bits of agent 2.0.3 ({@code TraceMarker}). */
public final class TraceFlags {

    public static final int DROP_INTERIM = 0x08;
    public static final int THREAD_NAME_ATTR = 0x100;
    public static final int ERROR_MARK = 0x1000;
    public static final int SENT_MARK = 0x2000;
    /** The exception that leaves the method that began the Span is expected (agent 3.0). */
    public static final int EXPECTED_ERROR = 0x4000;
    /** Flags of a Span the Local Tracer submitted without error: {@code SENT_MARK | THREAD_NAME_ATTR | DROP_INTERIM}. */
    public static final int DEFAULT = 0x2108;

    private TraceFlags() {
    }
}
