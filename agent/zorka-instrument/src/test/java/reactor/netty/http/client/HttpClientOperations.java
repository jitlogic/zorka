package reactor.netty.http.client;

import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import reactor.netty.Connection;
import reactor.netty.ConnectionObserver;
import reactor.netty.http.HttpOperations;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Test stub under Reactor Netty's name: the per-attempt client operations. {@code onInboundNext} handles a response
 * head as Reactor Netty does: {@code 100 Continue} sets {@code is100Continue}; a followed redirect sets
 * {@code redirecting} and continues as {@code onInboundError}.
 */
public class HttpClientOperations extends HttpOperations implements HttpClientRequest {

    private final HttpHeaders requestHeaders = new HttpHeaders(null);
    private volatile HttpResponse response;
    private volatile Map<String, String> sent;

    volatile RedirectClientException redirecting;
    volatile boolean retrying;
    volatile boolean is100Continue;
    volatile boolean started;
    volatile Throwable authenticating;

    HttpClientOperations(Connection c, ConnectionObserver listener) {
        super(c, listener);
    }

    @Override
    public HttpHeaders requestHeaders() {
        return requestHeaders;
    }

    public HttpResponseStatus status() {
        return response != null ? response.status() : null;
    }

    public final HttpVersion version() {
        if (response == null) {
            throw new IllegalStateException("HttpClientOperations not ready");
        }
        return response.protocolVersion();
    }

    /** The request head goes out (test stub: the headers are kept as sent). */
    void send() {
        started = true;
        sent = new LinkedHashMap<String, String>(requestHeaders.asMap());
    }

    /** @return the headers sent on the wire (tests only), null before the send */
    public Map<String, String> sentHeaders() {
        return sent;
    }

    @Override
    protected void onInboundNext(ChannelHandlerContext ctx, Object msg) {
        if (msg instanceof HttpResponse) {
            HttpResponse r = (HttpResponse) msg;
            int code = r.status().code();
            if (code == 100) {
                is100Continue = true;
                return;
            }
            response = r;
            String location = r.headers().get("location");
            if (code >= 300 && code < 400 && location != null) {
                redirecting = new RedirectClientException(location);
                onInboundError(redirecting);
            }
        } else {
            is100Continue = false; // the end of the interim response
        }
    }

    @Override
    protected void onInboundCancel() {
    }
}
