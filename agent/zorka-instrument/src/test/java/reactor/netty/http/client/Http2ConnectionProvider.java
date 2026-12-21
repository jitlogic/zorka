package reactor.netty.http.client;

import io.netty.resolver.AddressResolverGroup;
import reactor.netty.internal.shaded.reactor.pool.InstrumentedPool;
import reactor.netty.resources.PooledConnectionProvider;
import reactor.netty.transport.TransportConfig;

import java.net.SocketAddress;

/** Test stub under Reactor Netty's name: the HTTP/2 provider, the {@code String}-first {@code createPool} only. */
public final class Http2ConnectionProvider extends PooledConnectionProvider<Object> {

    public Http2ConnectionProvider(String name) {
        super(name);
    }

    @Override
    protected InstrumentedPool<Object> createPool(TransportConfig config, PoolFactory<Object> poolFactory,
                                                  SocketAddress remoteAddress,
                                                  AddressResolverGroup<?> resolverGroup) {
        return createPool("id", config, poolFactory, remoteAddress, resolverGroup);
    }

    @Override
    protected InstrumentedPool<Object> createPool(String id, TransportConfig config, PoolFactory<Object> poolFactory,
                                                  SocketAddress remoteAddress,
                                                  AddressResolverGroup<?> resolverGroup) {
        return new Http2Pool();
    }
}
