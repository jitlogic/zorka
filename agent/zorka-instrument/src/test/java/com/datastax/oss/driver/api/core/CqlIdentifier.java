package com.datastax.oss.driver.api.core;

/** Test stub named as the Cassandra java-driver's identifier: the unquoted name. */
public final class CqlIdentifier {

    private final String internal;

    private CqlIdentifier(String internal) {
        this.internal = internal;
    }

    public static CqlIdentifier fromInternal(String internal) {
        return internal != null ? new CqlIdentifier(internal) : null;
    }

    public String asInternal() {
        return internal;
    }
}
