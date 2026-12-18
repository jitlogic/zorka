package com.jitlogic.zico.collector.memory;

/**
 * Settings of a {@link MemoryStore}.
 *
 * @param maxSizeBytes cap of the summed {@code Span.sizeEstimate()} of the stored Spans; must be positive (no
 *                     other minimum)
 */
public record MemoryStoreConfig(long maxSizeBytes) {

    public MemoryStoreConfig {
        if (maxSizeBytes <= 0) {
            throw new IllegalArgumentException("maxSizeBytes must be positive: " + maxSizeBytes);
        }
    }
}
