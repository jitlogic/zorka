package reactor.netty.channel;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import reactor.netty.Connection;
import reactor.netty.ConnectionObserver;

/** Test stub under Reactor Netty's name, with the members of reactor-netty-core 1.1–1.4 the Probes hook. */
public class ChannelOperations implements Connection {

    private final Connection connection;
    private final ConnectionObserver listener;

    protected ChannelOperations(Connection connection, ConnectionObserver listener) {
        this.connection = connection;
        this.listener = listener;
    }

    protected ChannelOperations(ChannelOperations replaced) {
        this.connection = replaced.connection;
        this.listener = replaced.listener;
    }

    @Override
    public Channel channel() {
        return connection.channel();
    }

    protected ConnectionObserver listener() {
        return listener;
    }

    protected void onInboundNext(ChannelHandlerContext ctx, Object msg) {
    }

    protected void onInboundClose() {
    }

    protected void onInboundCancel() {
    }

    protected final void onInboundError(Throwable err) {
    }

    protected void onOutboundComplete() {
    }

    protected void onOutboundError(Throwable err) {
    }

    public final void onComplete() {
        onOutboundComplete();
    }

    public final void onError(Throwable t) {
        onOutboundError(t);
    }

    public void dispose() {
    }

    protected final void terminate() {
    }
}
