package com.jitlogic.zico.store.elastic;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Settings of an {@link ElasticStore}. Messages of rejected values name the {@code zico.store.elastic.*} keys
 * (kebab-case), so callers can pass them through unchanged.
 *
 * @param indexPrefix           index names are {@code <indexPrefix>-spans-%06d}; {@code [a-z0-9][a-z0-9_-]*}
 * @param shards                {@code number_of_shards} of new indexes
 * @param replicas              {@code number_of_replicas} of new indexes
 * @param indexSizeBytes        the active index is rotated when its primaries' store size exceeds this
 * @param indexCount            the oldest indexes are deleted while more than this many exist
 * @param batchSize             most documents per {@code _bulk} request
 * @param flushInterval         a batch is sent at the latest this long after its first Span was queued
 * @param queueSize             Spans waiting for the writer; more are dropped
 * @param termsSize             most buckets of the attribute names/values aggregations
 * @param rotationCheckInterval how often the active index size is checked
 */
public record ElasticStoreConfig(String indexPrefix, int shards, int replicas, long indexSizeBytes, int indexCount,
                                 int batchSize, Duration flushInterval, int queueSize, int termsSize,
                                 Duration rotationCheckInterval) {

    private static final Pattern PREFIX = Pattern.compile("[a-z0-9][a-z0-9_-]*");

    public ElasticStoreConfig {
        if (indexPrefix == null || !PREFIX.matcher(indexPrefix).matches()) {
            throw new IllegalArgumentException("index-prefix must match " + PREFIX + ": " + indexPrefix);
        }
        atLeast("shards", shards, 1);
        atLeast("replicas", replicas, 0);
        atLeast("index-size", indexSizeBytes, 1);
        atLeast("index-count", indexCount, 1);
        atLeast("batch-size", batchSize, 1);
        atLeast("queue-size", queueSize, 1);
        atLeast("terms-size", termsSize, 1);
        positive("flush-interval", flushInterval);
        positive("rotation-check-interval", rotationCheckInterval);
    }

    private static void atLeast(String key, long value, long min) {
        if (value < min) {
            throw new IllegalArgumentException(key + " must be at least " + min + ": " + value);
        }
    }

    private static void positive(String key, Duration d) {
        Objects.requireNonNull(d, key);
        if (d.isNegative() || d.isZero()) {
            throw new IllegalArgumentException(key + " must be positive: " + d);
        }
    }

    /** {@code <prefix>-spans-*}: every index of this Store. */
    String pattern() {
        return indexPrefix + "-spans-*";
    }
}
