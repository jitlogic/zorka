package io.r2dbc.pool;

/** Fake of r2dbc-pool. */
public interface PoolMetrics {
    int acquiredSize();

    int allocatedSize();

    int idleSize();

    int pendingAcquireSize();

    int getMaxAllocatedSize();

    int getMaxPendingAcquireSize();
}
