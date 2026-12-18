package com.jitlogic.zico.store.elastic.client;

import java.util.List;

/**
 * Outcome of a bulk request.
 *
 * @param errors whether any item failed
 * @param items  one per request operation, in request order
 */
public record BulkResult(boolean errors, List<BulkItem> items) {

    /** Outcome of one bulk item; {@code errorType} and {@code reason} are null on success. */
    public record BulkItem(int status, String errorType, String reason) {}
}
