package com.jitlogic.zico.collector;

/** The trace data of a Span, in whatever form a Store keeps it. */
public interface SpanPayload {

    /** Approximate heap size in bytes. */
    long sizeEstimate();
}
