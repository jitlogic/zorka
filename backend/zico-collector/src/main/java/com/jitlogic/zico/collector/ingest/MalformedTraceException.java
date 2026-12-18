package com.jitlogic.zico.collector.ingest;

/** Trace data that parses as CBOR but breaks the Method Call / Span structure. */
final class MalformedTraceException extends RuntimeException {

    MalformedTraceException(String message) {
        super(message);
    }
}
