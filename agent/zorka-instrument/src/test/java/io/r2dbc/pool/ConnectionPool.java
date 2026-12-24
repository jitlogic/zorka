package io.r2dbc.pool;

import java.util.Optional;

/** Fake of r2dbc-pool: its metrics are set by the test. */
public class ConnectionPool {

    /** As the private wrapper of the real pool. */
    private static final class PoolMetricsWrapper implements PoolMetrics {
        private final int max;
        private volatile int[] sizes = new int[3];

        PoolMetricsWrapper(int max) {
            this.max = max;
        }

        @Override
        public int acquiredSize() {
            return sizes[0];
        }

        @Override
        public int allocatedSize() {
            return sizes[0] + sizes[1];
        }

        @Override
        public int idleSize() {
            return sizes[1];
        }

        @Override
        public int pendingAcquireSize() {
            return sizes[2];
        }

        @Override
        public int getMaxAllocatedSize() {
            return max;
        }

        @Override
        public int getMaxPendingAcquireSize() {
            return Integer.MAX_VALUE;
        }
    }

    private final Optional<PoolMetrics> poolMetrics;

    public ConnectionPool(ConnectionPoolConfiguration configuration) {
        this.poolMetrics = Optional.of(new PoolMetricsWrapper(configuration.getMaxSize()));
    }

    public Optional<PoolMetrics> getMetrics() {
        return poolMetrics;
    }

    public void sizes(int acquired, int idle, int pending) {
        ((PoolMetricsWrapper) poolMetrics.get()).sizes = new int[]{acquired, idle, pending};
    }
}
