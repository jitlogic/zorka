package reactor.netty.resources;

import io.netty.channel.EventLoopGroup;

/** Test stub under Reactor Netty's name. */
public interface LoopResources {

    EventLoopGroup onClient(boolean useNative);

    EventLoopGroup onServer(boolean useNative);

    default EventLoopGroup onServerSelect(boolean useNative) {
        return onServer(useNative);
    }
}
