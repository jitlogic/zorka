package com.jitlogic.zico.collector;

/**
 * Outcome of one agent request.
 *
 * @param spans  Spans stored (ACCEPTED only); 0 for a trace that was already stored
 * @param reason why the request was rejected (REJECTED only)
 */
public record IngestResult(Status status, int spans, String reason) {

    public enum Status {
        ACCEPTED, UNKNOWN_SESSION, REJECTED
    }

    public static IngestResult accepted(int spans) {
        return new IngestResult(Status.ACCEPTED, spans, null);
    }

    public static IngestResult unknownSession() {
        return new IngestResult(Status.UNKNOWN_SESSION, 0, null);
    }

    public static IngestResult rejected(String reason) {
        return new IngestResult(Status.REJECTED, 0, reason);
    }
}
