package com.jitlogic.zico.collector;

/**
 * State of a Store.
 *
 * @param type      {@code memory}, {@code files} or {@code elastic}
 * @param spanCount -1 = unknown
 * @param usedBytes -1 = unknown
 * @param maxBytes  -1 = unknown or unlimited
 * @param message   free-text detail (index count, error, ...); may be null
 */
public record StoreStatus(String type, boolean available, long spanCount, long usedBytes, long maxBytes,
                          String message) {
}
