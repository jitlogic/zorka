package reactor.netty.transport;

import io.netty.channel.ChannelHandlerContext;

/** Test stub under Reactor Netty's name: the acceptor handler of the server channel gets each accepted child. */
public class ServerTransport {

    public static final class Acceptor {

        public void channelRead(ChannelHandlerContext ctx, Object msg) {
        }
    }

    private ServerTransport() {
    }
}
