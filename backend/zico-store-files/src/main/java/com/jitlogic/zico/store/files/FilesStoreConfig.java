package com.jitlogic.zico.store.files;

import java.nio.file.Path;
import java.time.Duration;

/**
 * Settings of a read-write {@link FilesStore}.
 *
 * @param dir              segment directory; created by {@link FilesStore#open}
 * @param segmentSizeBytes a new segment starts when the uncompressed bytes of the current one reach this
 * @param compress         compression of new segments
 * @param maxSizeBytes     retention: on-disk bytes of all segments; at least {@code segmentSizeBytes}
 * @param maxAge           retention: segments last modified longer ago are deleted; null = no age limit
 * @throws IllegalArgumentException for a null {@code dir}/{@code compress}, a size that is not positive, a
 *                                  {@code maxAge} that is not positive, or {@code maxSizeBytes < segmentSizeBytes}
 */
public record FilesStoreConfig(Path dir, long segmentSizeBytes, Compression compress, long maxSizeBytes,
                               Duration maxAge) {

    public FilesStoreConfig {
        if (dir == null) {
            throw new IllegalArgumentException("dir must be set");
        }
        if (compress == null) {
            throw new IllegalArgumentException("compress must be set");
        }
        if (segmentSizeBytes <= 0) {
            throw new IllegalArgumentException("segment size must be positive: " + segmentSizeBytes);
        }
        if (maxSizeBytes <= 0) {
            throw new IllegalArgumentException("max size must be positive: " + maxSizeBytes);
        }
        if (maxAge != null && (maxAge.isNegative() || maxAge.isZero())) {
            throw new IllegalArgumentException("max age must be positive: " + maxAge);
        }
        if (maxSizeBytes < segmentSizeBytes) {
            throw new IllegalArgumentException("max size (" + maxSizeBytes + ") must not be smaller than segment size ("
                    + segmentSizeBytes + ")");
        }
    }
}
