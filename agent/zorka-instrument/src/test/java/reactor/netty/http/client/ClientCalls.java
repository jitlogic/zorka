package reactor.netty.http.client;

import io.netty.channel.ChannelHandlerContext;
import reactor.core.publisher.Mono;
import reactor.netty.Connection;
import reactor.netty.ConnectionObserver;
import reactor.netty.channel.ChannelOperations;
import reactor.netty.channel.TestCalls;
import reactor.netty.internal.shaded.reactor.pool.InstrumentedPool;

import java.net.SocketAddress;

/**
 * Test helper (no Reactor Netty class): stands in for {@code HttpClient}'s public API and drives the package-private
 * client members as Reactor Netty's event loop does.
 */
public final class ClientCalls {

    private ClientCalls() {
    }

    /** {@code HttpClient...send(fn).response()}: the connect Mono of a request. */
    public static Mono<Object> connect(HttpClientConfig config) {
        return new HttpClientConnect.MonoHttpConnect(config);
    }

    /** @return the handler a subscription of the connect Mono made */
    public static Object handler(Mono<?> connect) {
        return ((HttpClientConnect.MonoHttpConnect) connect).handler;
    }

    /** A connection was acquired: new operations for one attempt. */
    public static HttpClientOperations operations(Connection c, ConnectionObserver listener) {
        return new HttpClientOperations(c, listener);
    }

    /** One attempt on the event loop: {@code requestWithBody}, then the send it returns. */
    public static void attempt(Mono<?> connect, HttpClientOperations ops) {
        ((HttpClientConnect.MonoHttpConnect) connect).handler.requestWithBody(ops).block();
    }

    /** @return true when the error was retried (a redirect or a retried reset) */
    public static boolean fail(Mono<?> connect, Throwable t) {
        return ((HttpClientConnect.MonoHttpConnect) connect).fail(t);
    }

    /**
     * A response head (or other inbound message) arrives; a followed redirect fails the attempt (the retry filter
     * passes it) and disposes of its operations, as Reactor Netty does.
     */
    public static void inbound(Mono<?> connect, HttpClientOperations ops, ChannelHandlerContext ctx, Object msg) {
        ops.onInboundNext(ctx, msg);
        if (ops.redirecting != null) {
            fail(connect, ops.redirecting);
            ops.dispose();
        }
    }

    public static void inboundCancel(HttpClientOperations ops) {
        ops.onInboundCancel();
    }

    /** Marks the operations as being retried (a reset of a reused connection). */
    public static void retrying(HttpClientOperations ops) {
        ops.retrying = true;
    }

    /** A pool of the HTTP/2 provider for a remote address. */
    public static InstrumentedPool<?> http2Pool(Http2ConnectionProvider provider, SocketAddress address) {
        return provider.createPool("id", null, null, address, null);
    }

    public static void outboundError(ChannelOperations ops, Throwable t) {
        TestCalls.outboundError(ops, t);
    }
}
