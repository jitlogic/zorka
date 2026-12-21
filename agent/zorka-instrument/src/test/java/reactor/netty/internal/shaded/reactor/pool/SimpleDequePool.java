package reactor.netty.internal.shaded.reactor.pool;

/** Test stub under reactor-pool's (shaded) name: not public, its metrics an object of their own. */
class SimpleDequePool<T> implements InstrumentedPool<T> {

    private volatile int acquired;
    private volatile int idle;
    private volatile int pending;

    @Override
    public PoolMetrics metrics() {
        return new PoolMetrics() {
            @Override
            public int acquiredSize() {
                return acquired;
            }

            @Override
            public int idleSize() {
                return idle;
            }

            @Override
            public int pendingAcquireSize() {
                return pending;
            }
        };
    }

    @Override
    public void set(int acquired, int idle, int pending) {
        this.acquired = acquired;
        this.idle = idle;
        this.pending = pending;
    }
}
