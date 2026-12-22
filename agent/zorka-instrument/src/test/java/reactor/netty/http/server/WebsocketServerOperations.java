package reactor.netty.http.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PongWebSocketFrame;

import java.util.function.Consumer;

/**
 * Test stub under Reactor Netty's name: the operations of an upgraded server WebSocket. Close, ping and pong frames
 * are handled here; data frames go on through {@code super.onInboundNext} to the session's receiver, synchronously.
 */
public class WebsocketServerOperations extends HttpServerOperations {

    private final Consumer<Object> receiver;
    private volatile boolean closed;

    public WebsocketServerOperations(HttpServerOperations replaced, Consumer<Object> receiver) {
        super(replaced);
        this.receiver = receiver;
    }

    @Override
    public void onInboundNext(ChannelHandlerContext ctx, Object frame) {
        if (frame instanceof CloseWebSocketFrame) {
            closed = true;
            return;
        }
        if (frame instanceof PingWebSocketFrame || frame instanceof PongWebSocketFrame) {
            return;
        }
        super.onInboundNext(ctx, frame);
        receiver.accept(frame);
    }

    public boolean isClosed() {
        return closed;
    }
}
