package io.github.resilience4j.bulkhead;

/** Fake of the exception of a call that a full bulkhead refuses. */
public class BulkheadFullException extends RuntimeException {

    public BulkheadFullException(String message) {
        super(message);
    }
}
