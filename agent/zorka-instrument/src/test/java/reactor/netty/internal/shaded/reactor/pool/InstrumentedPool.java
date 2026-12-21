package reactor.netty.internal.shaded.reactor.pool;

/** Test stub under the name of Reactor Netty's shaded reactor-pool: {@code metrics()} and its counters. */
public interface InstrumentedPool<T> {

    PoolMetrics metrics();

    /** Test only: sets the counters. */
    void set(int acquired, int idle, int pending);

    interface PoolMetrics {

        int acquiredSize();

        int idleSize();

        int pendingAcquireSize();
    }
}
