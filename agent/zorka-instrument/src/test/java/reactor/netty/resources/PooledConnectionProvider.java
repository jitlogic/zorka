package reactor.netty.resources;

import io.netty.resolver.AddressResolverGroup;
import reactor.netty.internal.shaded.reactor.pool.InstrumentedPool;
import reactor.netty.transport.TransportConfig;

import java.net.SocketAddress;

/** Test stub under Reactor Netty's name: {@code name()} and the {@code createPool} overloads (1.1.19 and later). */
public abstract class PooledConnectionProvider<T> implements ConnectionProvider {

    private final String name;

    protected PooledConnectionProvider(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    protected abstract InstrumentedPool<T> createPool(TransportConfig config, PoolFactory<T> poolFactory,
                                                      SocketAddress remoteAddress,
                                                      AddressResolverGroup<?> resolverGroup);

    protected InstrumentedPool<T> createPool(String id, TransportConfig config, PoolFactory<T> poolFactory,
                                             SocketAddress remoteAddress, AddressResolverGroup<?> resolverGroup) {
        return createPool(config, poolFactory, remoteAddress, resolverGroup);
    }

    protected static final class PoolFactory<T> {
    }
}
