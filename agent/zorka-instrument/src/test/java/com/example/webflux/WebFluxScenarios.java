package com.example.webflux;

import com.example.http.Ext;
import com.example.http.TestServlet;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpRequest;
import org.springframework.http.server.reactive.ReactorServerHttpRequest;
import org.springframework.http.server.reactive.ReactorServerHttpResponse;
import org.springframework.web.server.WebExceptionHandler;
import org.springframework.web.server.adapter.HttpWebHandlerAdapter;
import reactor.netty.ConnectionObserver;
import reactor.netty.channel.ChannelOperationsHandler;
import reactor.netty.channel.TestCalls;
import reactor.netty.http.server.HttpServerOperations;
import reactor.netty.resources.DefaultLoopResources;
import reactor.netty.transport.ServerTransport;

import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Entry points of the WebFlux tests (public static, reached through {@code TransformingLoader.call}). A scenario is a
 * map: {@code method} (GET), {@code uri}, {@code headers} ({@code Map<String, String>}), {@code route} (the one
 * mapped template; none: every path is unmatched), {@code functional}, {@code action} (of {@link Actions}),
 * {@code handlers} ({@code boot}: every error resolved, 500 for non-status errors; {@code status}: only status
 * errors), {@code observation} (the Framework 6.1+ {@code handleUnresolvedError}), {@code end} (the terminal callback:
 * {@code complete}, {@code error}, {@code errorInactive} (on a closed channel), {@code outboundError}, {@code close}, {@code dispose}, {@code terminate},
 * {@code terminateInternal}, {@code none}), {@code broken} and {@code brokenEnd} (the
 * getter of the operations that throws while the request begins, or ends), {@code ext} (the {@link Ext} of the fixture Module).
 */
public final class WebFluxScenarios {

    private WebFluxScenarios() {
    }

    /** Serves one request on Reactor Netty; @return what happened ({@code ops}, {@code exchange}, {@code body}, ...) */
    public static Map<String, Object> serve(final Map<String, Object> spec) {
        final Map<String, Object> result = new ConcurrentHashMap<String, Object>();
        if (spec.get("ext") != null) {
            result.put("ext", spec.get("ext"));
        }
        FakeChannel ch = new FakeChannel(8080);
        final HttpWebHandlerAdapter adapter = adapter(spec, result);
        ConnectionObserver observer = (conn, state) -> {
            HttpServerOperations ops = (HttpServerOperations) conn;
            adapter.handle(new ReactorServerHttpRequest(ops, path(ops.uri())), new ReactorServerHttpResponse(ops));
        };
        boolean hostile = Boolean.TRUE.equals(spec.get("hostile"));
        HttpRequest req = new HttpRequest(str(spec, "method", "GET"), str(spec, "uri", "/"),
            hostile ? new Hostile.Headers() : new HttpHeaders(headers(spec)));
        HttpServerOperations.broken((String) spec.get("broken"));
        HttpServerOperations ops = HttpServerOperations.create(ch, observer, req,
            new InetSocketAddress("127.0.0.1", 50000));
        result.put("ops", ops);
        HttpServerOperations.broken(null);
        try {
            new ChannelOperationsHandler(ops).channelRead(ch, req);
        } catch (RuntimeException e) {
            result.put("thrown", e);
        }
        HttpServerOperations.broken((String) spec.get("brokenEnd"));
        end(ops, ch, str(spec, "end", "complete"));
        HttpServerOperations.broken(null);
        result.put("status", ops.status().code());
        return result;
    }

    /** Ends the request with one terminal callback, as Reactor Netty would. */
    public static void end(HttpServerOperations ops, FakeChannel ch, String end) {
        switch (end) {
            case "complete":
                ops.markSentHeaders();
                ops.onComplete();
                break;
            case "error":
                ops.onError(new IllegalStateException("handler error"));
                break;
            case "errorInactive":
                ch.deactivate();
                ops.onError(new IllegalStateException("handler error"));
                break;
            case "outboundError":
                ops.markSentHeaders();
                TestCalls.outboundError(ops, new java.io.IOException("broken pipe"));
                break;
            case "close":
                new ChannelOperationsHandler(ops).channelInactive(ch);
                break;
            case "dispose":
                ops.dispose();
                break;
            case "terminate":
                TestCalls.terminate(ops);
                break;
            case "terminateInternal":
                HttpServerOperations.terminateInternal(ops);
                break;
            default:
                break;
        }
    }

    /** The same request in a servlet (servlet-hosted WebFlux): no Reactor Netty request begins, Spring runs inside. */
    public static Map<String, Object> servletHosted(final Map<String, Object> spec, final Object servletRequest,
                                                    final Object servletResponse) {
        final Map<String, Object> result = new ConcurrentHashMap<String, Object>();
        final HttpWebHandlerAdapter adapter = adapter(spec, result);
        new TestServlet(() -> {
            FakeChannel ch = new FakeChannel(8080);
            HttpRequest req = new HttpRequest("GET", str(spec, "uri", "/"), new HttpHeaders(null));
            result.put("ops", HttpServerOperations.create(ch, null, req, new InetSocketAddress("127.0.0.1", 1)));
            adapter.handle(new ReactorServerHttpRequest(servletRequest, str(spec, "uri", "/")),
                new ReactorServerHttpResponse(servletResponse));
        }).service((javax.servlet.ServletRequest) servletRequest, (javax.servlet.ServletResponse) servletResponse);
        return result;
    }

    /** A reactor-core task made on the calling thread (to run later on any thread). */
    public static Runnable task(Runnable work) {
        return reactor.core.scheduler.TestSchedulers.task(work);
    }

    /** Server loop resources: the server group of a {@code LoopResources} is asked for, as a server bind does. */
    public static Object serverLoops(FakeLoopGroup server, FakeLoopGroup client) {
        DefaultLoopResources loops = new DefaultLoopResources(server, client);
        loops.onServer(false);
        loops.onClient(false);
        return loops;
    }

    /** Accepts a child channel on {@code port}; @return the channel */
    public static FakeChannel accept(int port) {
        FakeChannel child = new FakeChannel(port);
        new ServerTransport.Acceptor().channelRead(new FakeChannel(port), child);
        return child;
    }

    /** The channel closes: Reactor Netty's handler sees it inactive. */
    public static void inactive(FakeChannel ch) {
        new ChannelOperationsHandler(null).channelInactive(ch);
    }

    private static HttpWebHandlerAdapter adapter(Map<String, Object> spec, Map<String, Object> result) {
        String handlers = str(spec, "handlers", "boot");
        List<WebExceptionHandler> hs = "none".equals(handlers) ? Collections.<WebExceptionHandler>emptyList()
            : Collections.<WebExceptionHandler>singletonList(new StatusExceptionHandler("boot".equals(handlers)));
        return new HttpWebHandlerAdapter(new FakeDispatcher(spec, result), hs,
            Boolean.TRUE.equals(spec.get("observation")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> headers(Map<String, Object> spec) {
        return (Map<String, String>) spec.get("headers");
    }

    private static String str(Map<String, Object> spec, String key, String dflt) {
        Object v = spec.get(key);
        return v != null ? v.toString() : dflt;
    }

    private static String path(String uri) {
        int q = uri.indexOf('?');
        return q >= 0 ? uri.substring(0, q) : uri;
    }
}
