package reactor.netty.internal.shaded.reactor.pool;

/** Test stub under reactor-pool's (shaded) name: makes the pools. */
public final class PoolBuilder {

    private PoolBuilder() {
    }

    public static <T> InstrumentedPool<T> buildPool() {
        return new SimpleDequePool<T>();
    }
}
