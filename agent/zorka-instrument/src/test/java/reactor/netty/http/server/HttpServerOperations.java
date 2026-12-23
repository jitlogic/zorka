package reactor.netty.http.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import reactor.netty.Connection;
import reactor.netty.ConnectionObserver;
import reactor.netty.http.HttpOperations;

import java.net.InetSocketAddress;

/**
 * Test stub under Reactor Netty's name: the per-request operations object, with a main constructor whose first
 * argument is the {@link Connection} and the copy constructor of the WebSocket upgrade; {@code onInboundNext} hands
 * the request head to the listener (the server's handler), as Reactor Netty does.
 */
public class HttpServerOperations extends HttpOperations {

    private final HttpRequest nettyRequest;
    private final InetSocketAddress remote;
    private static volatile String broken;

    private volatile HttpResponseStatus status = new HttpResponseStatus(200);

    HttpServerOperations(Connection c, ConnectionObserver listener, HttpRequest nettyRequest,
                         InetSocketAddress remote, boolean secured) {
        super(c, listener);
        this.nettyRequest = nettyRequest;
        this.remote = remote;
    }

    HttpServerOperations(HttpServerOperations replaced) {
        super(replaced);
        this.nettyRequest = replaced.nettyRequest;
        this.remote = replaced.remote;
    }

    /** The server's own factory (Reactor Netty's {@code HttpTrafficHandler}). */
    public static HttpServerOperations create(Connection c, ConnectionObserver listener, HttpRequest req,
                                              InetSocketAddress remote) {
        return new HttpServerOperations(c, listener, req, remote, false);
    }

    /** The WebSocket upgrade's replacement (copy constructor). */
    public static HttpServerOperations upgrade(HttpServerOperations replaced) {
        return new HttpServerOperations(replaced);
    }

    public HttpMethod method() {
        check("method");
        return nettyRequest.method();
    }

    public String uri() {
        check("uri");
        return nettyRequest.uri();
    }

    public String scheme() {
        check("scheme");
        return "http";
    }

    public String hostName() {
        check("hostName");
        return "localhost";
    }

    public int hostPort() {
        check("hostPort");
        return 8080;
    }

    public InetSocketAddress remoteAddress() {
        check("remoteAddress");
        return remote;
    }

    public String protocol() {
        check("protocol");
        return "HTTP/1.1";
    }

    public HttpHeaders requestHeaders() {
        check("requestHeaders");
        return nettyRequest.headers();
    }

    public HttpResponseStatus status() {
        check("status");
        return status;
    }

    public HttpServerOperations status(HttpResponseStatus status) {
        this.status = status;
        return this;
    }

    @Override
    protected void onInboundNext(ChannelHandlerContext ctx, Object msg) {
        if (msg instanceof HttpRequest) {
            listener().onStateChange(this, "REQUEST_RECEIVED");
        }
    }

    @Override
    protected void onInboundClose() {
    }

    @Override
    protected void onOutboundComplete() {
    }

    @Override
    protected void onOutboundError(Throwable err) {
    }

    void terminateInternal() {
    }

    /** Test helper: the getter of that name throws from now on, for every object (null: none). */
    public static void broken(String getter) {
        broken = getter;
    }

    private static void check(String getter) {
        if (getter.equals(broken)) {
            throw new IllegalStateException(getter);
        }
    }

    /** Test helper: Reactor Netty's {@code terminateInternal} path. */
    public static void terminateInternal(HttpServerOperations ops) {
        ops.terminateInternal();
    }
}
