package reactor.netty.http.client;

import reactor.netty.internal.shaded.reactor.pool.InstrumentedPool;

/** Test stub under Reactor Netty's name: the HTTP/2 pool, its own metrics (not public, final before 1.4). */
final class Http2Pool implements InstrumentedPool<Object>, InstrumentedPool.PoolMetrics {

    volatile int acquired;
    volatile int idle;
    volatile int pending;

    @Override
    public PoolMetrics metrics() {
        return this;
    }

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

    @Override
    public void set(int acquired, int idle, int pending) {
        this.acquired = acquired;
        this.idle = idle;
        this.pending = pending;
    }
}
