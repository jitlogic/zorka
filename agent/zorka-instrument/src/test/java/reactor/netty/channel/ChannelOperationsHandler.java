package reactor.netty.channel;

import io.netty.channel.ChannelHandlerContext;

/** Test stub under Reactor Netty's name: the pipeline handler of every Reactor Netty channel. */
public class ChannelOperationsHandler {

    private final ChannelOperations ops;

    public ChannelOperationsHandler(ChannelOperations ops) {
        this.ops = ops;
    }

    public final void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (ops != null) {
            ops.onInboundNext(ctx, msg);
        }
    }

    public final void channelInactive(ChannelHandlerContext ctx) {
        if (ops != null) {
            ops.onInboundClose();
        }
    }
}
