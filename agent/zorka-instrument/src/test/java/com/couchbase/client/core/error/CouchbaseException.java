package com.couchbase.client.core.error;

/** Fake of the SDK's exceptions; the real {@code getMessage()} appends the error context, which holds the document id. */
public class CouchbaseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public CouchbaseException(String message) {
        super(message);
    }
}
