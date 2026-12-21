package com.example.webclient;

import com.example.http.OuterClient;
import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.example.http.TestServlet;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpResponse;
import org.reactivestreams.Subscription;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.DefaultClientRequestBuilder;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.ExchangeFunctions;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;
import reactor.netty.Connection;
import reactor.netty.http.client.ClientCalls;
import reactor.netty.http.client.Http2ConnectionProvider;
import reactor.netty.http.client.HttpClientConfig;
import reactor.netty.http.client.HttpClientOperations;
import reactor.netty.internal.shaded.reactor.pool.InstrumentedPool;
import reactor.netty.resources.DefaultPooledConnectionProvider;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Entry points of the {@code libs/webclient} tests (public static, reached through {@code TransformingLoader.call}).
 * A request is a flow map: {@code request} (WebClient's {@code ClientRequest}), {@code connect} (Reactor Netty's
 * connect Mono), {@code ops} (the operations of the last attempt), and what the subscriber got ({@code value},
 * {@code error}). The test drives the event loop's steps: {@link #attempt}, {@link #respond}, {@link #fail},
 * {@link #cancel}.
 */
public final class WebClientScenarios {

    private static final Conn CONN = new Conn();

    private WebClientScenarios() {
    }

    /** A WebClient exchange subscribed on the calling thread (Spring's connector, Reactor Netty underneath). */
    public static Map<String, Object> webClient(String method, String url, Map<String, String> headers) {
        return exchange(new ReactorClientHttpConnector(), method, url, headers);
    }

    /** A WebClient exchange over an application's subclass of Spring's connector (its own class name). */
    public static Map<String, Object> webClientSubclass(String method, String url) {
        return exchange(new AppConnector(), method, url, null);
    }

    /** An application's subclass of Spring's Reactor Netty connector: it inherits {@code connect}. */
    public static class AppConnector extends ReactorClientHttpConnector {
    }

    private static Map<String, Object> exchange(ReactorClientHttpConnector connector, String method, String url,
                                                Map<String, String> headers) {
        Map<String, Object> flow = new ConcurrentHashMap<String, Object>();
        ExchangeFunction fn = ExchangeFunctions.create(connector);
        DefaultClientRequestBuilder b = new DefaultClientRequestBuilder(HttpMethod.valueOf(method), URI.create(url));
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                b.header(e.getKey(), e.getValue());
            }
        }
        ClientRequest req = b.build();
        flow.put("request", req);
        Mono<Object> exchange = fn.exchange(req);
        exchange.subscribe(subscriber(flow));
        flow.put("connect", connector.lastConnect());
        return flow;
    }

    /**
     * A WebClient exchange over a connector that is not Reactor Netty's (JDK's), subscribed on the calling thread; it
     * completes, or fails with {@code error}, at once. {@code sent} holds the headers written into its request.
     */
    public static Map<String, Object> webClientJdk(String method, String url, Throwable error) {
        Map<String, Object> flow = new ConcurrentHashMap<String, Object>();
        JdkClientHttpConnector connector = new JdkClientHttpConnector(error);
        ClientRequest req = new DefaultClientRequestBuilder(HttpMethod.valueOf(method), URI.create(url)).build();
        flow.put("request", req);
        ExchangeFunctions.create(connector).exchange(req).subscribe(subscriber(flow));
        Map<String, String> sent = new HashMap<String, String>();
        connector.lastHeaders().forEach((String n, java.util.List<String> v) -> sent.put(n, v.get(0)));
        flow.put("sent", sent);
        return flow;
    }

    /**
     * Reactor Netty's {@code HttpClient} used directly, subscribed on the calling thread; its {@code send} function
     * (none for a null {@code send}) sets {@code appTraceparent} when given.
     */
    public static Map<String, Object> direct(String method, String url, boolean send, final String appTraceparent) {
        Map<String, Object> flow = new ConcurrentHashMap<String, Object>();
        HttpClientConfig config = new HttpClientConfig(method, url, !send ? null : (request, outbound) -> {
            if (appTraceparent != null) {
                request.requestHeaders().set("traceparent", appTraceparent);
            }
            return null;
        });
        Mono<Object> connect = ClientCalls.connect(config);
        connect.subscribe(subscriber(flow));
        flow.put("connect", connect);
        return flow;
    }

    /** One attempt on a new connection; @return the headers sent on the wire */
    @SuppressWarnings("unchecked")
    public static Map<String, String> attempt(Map<String, Object> flow) {
        HttpClientOperations ops = ClientCalls.operations(CONN, null);
        flow.put("ops", ops);
        ClientCalls.attempt((Mono<Object>) flow.get("connect"), ops);
        return ops.sentHeaders();
    }

    /** The response head of the last attempt; a 3xx with a {@code location} is followed. */
    @SuppressWarnings("unchecked")
    public static void respond(Map<String, Object> flow, int status, String version, String location) {
        HttpHeaders h = new HttpHeaders(location != null ? Collections.singletonMap("location", location) : null);
        ClientCalls.inbound((Mono<Object>) flow.get("connect"), ops(flow), CONN,
            new HttpResponse(status, version, h));
    }

    /** A body chunk of the last attempt (no response head). */
    @SuppressWarnings("unchecked")
    public static void chunk(Map<String, Object> flow) {
        ClientCalls.inbound((Mono<Object>) flow.get("connect"), ops(flow), CONN, "chunk");
    }

    /** The request fails (refused, reset, ...); @return true when Reactor Netty retries it */
    @SuppressWarnings("unchecked")
    public static boolean fail(Map<String, Object> flow, Throwable t) {
        return ClientCalls.fail((Mono<Object>) flow.get("connect"), t);
    }

    /** The subscriber cancels: {@code cancel} ({@code onInboundCancel}) or {@code dispose}. */
    public static void cancel(Map<String, Object> flow, String how) {
        HttpClientOperations ops = ops(flow);
        if ("dispose".equals(how)) {
            ops.dispose();
        } else {
            ClientCalls.inboundCancel(ops);
        }
    }

    /** The operations of the last attempt are retried (a reset of a reused connection). */
    public static void retrying(Map<String, Object> flow) {
        ClientCalls.retrying(ops(flow));
    }

    public static HttpClientOperations ops(Map<String, Object> flow) {
        return (HttpClientOperations) flow.get("ops");
    }

    @SuppressWarnings("unchecked")
    public static Object handler(Map<String, Object> flow) {
        return ClientCalls.handler((Mono<Object>) flow.get("connect"));
    }

    /** Writes the flow's {@code ClientRequest} into a {@link HostileRequest}; @return what {@code writeTo} returned */
    public static Object hostileWrite(Map<String, Object> flow) {
        return ((ClientRequest) flow.get("request")).writeTo(new HostileRequest(),
            org.springframework.web.reactive.function.client.ExchangeStrategies.withDefaults());
    }

    /** A servlet request running the body (a server Span on the calling thread). */
    public static void server(Runnable body) {
        new TestServlet(body).service(new TestRequest("GET", "/front"), new TestResponse(200));
    }

    /** An outer client request (the fixture's {@code OuterClient}) running the body; @return the outer status */
    public static int outer(final Runnable body) {
        return new OuterClient((headers, url) -> {
            body.run();
            return 200;
        }).execute(new HashMap<String, String>(), "http://outer/x", 1);
    }

    private static final Map<String, Object> PROVIDERS = new ConcurrentHashMap<String, Object>();

    /** A pool of the HTTP/1.1 provider {@code name} for {@code host:port}, through all overloads or the oldest. */
    public static Object pool(String name, String host, int port, boolean all) {
        DefaultPooledConnectionProvider p = (DefaultPooledConnectionProvider) PROVIDERS.computeIfAbsent("h1:" + name,
            n -> new DefaultPooledConnectionProvider(name));
        return DefaultPooledConnectionProvider.pool(p, new InetSocketAddress(host, port), all);
    }

    /** A pool of the HTTP/2 provider {@code name} for {@code host:port}. */
    public static Object http2Pool(String name, String host, int port) {
        Http2ConnectionProvider p = (Http2ConnectionProvider) PROVIDERS.computeIfAbsent("h2:" + name,
            n -> new Http2ConnectionProvider(name));
        return ClientCalls.http2Pool(p, new InetSocketAddress(host, port));
    }

    public static void setPool(Object pool, int acquired, int idle, int pending) {
        ((InstrumentedPool<?>) pool).set(acquired, idle, pending);
    }

    private static CoreSubscriber<Object> subscriber(final Map<String, Object> flow) {
        return new CoreSubscriber<Object>() {
            @Override
            public void onSubscribe(Subscription s) {
            }

            @Override
            public void onNext(Object o) {
                flow.put("value", o);
            }

            @Override
            public void onError(Throwable t) {
                flow.put("error", t);
            }

            @Override
            public void onComplete() {
            }
        };
    }

    /** A connection: channel, context and Reactor Netty connection in one. */
    static final class Conn implements Connection, Channel, ChannelHandlerContext {

        @Override
        public Channel channel() {
            return this;
        }

        @Override
        public SocketAddress localAddress() {
            return new InetSocketAddress("127.0.0.1", 50000);
        }

        @Override
        public boolean isActive() {
            return true;
        }
    }
}
