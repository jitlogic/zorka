package com.couchbase.client.core.msg;

/** Fake reason of a cancellation. */
public class CancellationReason {

    public static final CancellationReason TIMEOUT = new CancellationReason("TIMEOUT");
    public static final CancellationReason SHUTDOWN = new CancellationReason("SHUTDOWN");

    private final String identifier;

    private CancellationReason(String identifier) {
        this.identifier = identifier;
    }

    public String identifier() {
        return identifier;
    }
}
