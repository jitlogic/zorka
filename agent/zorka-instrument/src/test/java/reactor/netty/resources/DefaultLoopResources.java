package reactor.netty.resources;

import io.netty.channel.EventLoopGroup;

/** Test stub under Reactor Netty's name: the loop groups are given. */
public class DefaultLoopResources implements LoopResources {

    private final EventLoopGroup server;
    private final EventLoopGroup client;

    public DefaultLoopResources(EventLoopGroup server, EventLoopGroup client) {
        this.server = server;
        this.client = client;
    }

    @Override
    public EventLoopGroup onClient(boolean useNative) {
        return client;
    }

    @Override
    public EventLoopGroup onServer(boolean useNative) {
        return server;
    }
}
