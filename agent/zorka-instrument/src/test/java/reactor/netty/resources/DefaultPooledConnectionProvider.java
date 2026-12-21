package reactor.netty.resources;

import io.netty.resolver.AddressResolverGroup;
import reactor.netty.internal.shaded.reactor.pool.InstrumentedPool;
import reactor.netty.internal.shaded.reactor.pool.PoolBuilder;
import reactor.netty.transport.TransportConfig;

import java.net.SocketAddress;

/**
 * Test stub under Reactor Netty's name: the HTTP/1.1 provider. Its six-argument {@code createPool} (1.3+) delegates to
 * the five-argument one, which delegates to the four-argument one: one pool passes every overload.
 */
public final class DefaultPooledConnectionProvider extends PooledConnectionProvider<Object> {

    public DefaultPooledConnectionProvider(String name) {
        super(name);
    }

    @Override
    protected InstrumentedPool<Object> createPool(TransportConfig config, PoolFactory<Object> poolFactory,
                                                  SocketAddress remoteAddress,
                                                  AddressResolverGroup<?> resolverGroup) {
        return PoolBuilder.buildPool();
    }

    protected InstrumentedPool<Object> createPool(String id, TransportConfig config, PoolFactory<Object> poolFactory,
                                                  SocketAddress remoteAddress, AddressResolverGroup<?> resolverGroup,
                                                  ConnectionProvider.MeterRegistrar registrar) {
        return createPool(id, config, poolFactory, remoteAddress, resolverGroup);
    }

    /** Test helper: a pool for a remote address, through the newest overload ({@code all}) or the oldest. */
    public static InstrumentedPool<?> pool(DefaultPooledConnectionProvider p, SocketAddress address, boolean all) {
        return all ? p.createPool("id", null, null, address, null, null) : p.createPool(null, null, address, null);
    }
}
