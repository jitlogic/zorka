package com.example.codecs;

import com.example.webclient.WebClientScenarios;
import com.example.webflux.FakeChannel;
import com.example.webflux.WebFluxScenarios;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpRequest;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Decoder;
import org.springframework.core.codec.Encoder;
import org.springframework.core.codec.Hints;
import org.springframework.core.codec.StringDecoder;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ReactiveHttpInputMessage;
import org.springframework.http.ReactiveHttpOutputMessage;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.http.client.reactive.ReactorClientHttpRequest;
import org.springframework.http.codec.DecoderHttpMessageReader;
import org.springframework.http.codec.EncoderHttpMessageWriter;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.http.server.reactive.ReactorServerHttpRequest;
import org.springframework.http.server.reactive.ReactorServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.DefaultClientRequestBuilder;
import org.springframework.web.reactive.function.client.ExchangeFunctions;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.server.HttpServerOperations;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WebFlux and WebClient bodies through the fakes of spring-web's generic writer and reader and the Jackson codecs.
 * A server flow ({@link #server}) is a request open under its Reactor Netty operations ({@code ops}), with Spring's
 * request and response over them ({@code request}, {@code response}); a client flow ({@link #client}) is a WebClient
 * exchange whose body is written at its attempt.
 */
public final class ReactiveScenarios {

    private ReactiveScenarios() {
    }

    /** A WebFlux server request, open until {@link #end}. */
    public static Map<String, Object> server() {
        Map<String, Object> flow = new ConcurrentHashMap<String, Object>();
        FakeChannel ch = new FakeChannel(8080);
        HttpRequest req = new HttpRequest("POST", "/codecs/json", new HttpHeaders(null));
        HttpServerOperations ops = HttpServerOperations.create(ch, (c, s) -> { }, req,
            new InetSocketAddress("127.0.0.1", 50000));
        flow.put("ch", ch);
        flow.put("ops", ops);
        ReactorServerHttpRequest request = new ReactorServerHttpRequest(ops, "/codecs/json");
        flow.put("base", request);
        flow.put("request", request);
        flow.put("response", new ReactorServerHttpResponse(ops));
        return flow;
    }

    /** Wraps the flow's request and response in two decorators each (as filters and mutated exchanges do). */
    public static void decorate(Map<String, Object> flow) {
        flow.put("request", new ServerHttpRequestDecorator(new ServerHttpRequestDecorator(
            (ServerHttpRequest) flow.get("request"))));
        flow.put("response", new ServerHttpResponseDecorator(new ServerHttpResponseDecorator(
            (ServerHttpResponse) flow.get("response"))));
    }

    /** The flow's request becomes the one WebFlux makes of a part of its multipart body ({@code @RequestPart}). */
    public static void part(Map<String, Object> flow) {
        flow.put("request", org.springframework.web.reactive.result.method.annotation.RequestPartMethodArgumentResolver
            .partRequest((ServerHttpRequest) flow.get("request")));
    }

    /** The server request completes (its terminal event). */
    public static void end(Map<String, Object> flow) {
        WebFluxScenarios.end((HttpServerOperations) flow.get("ops"), (FakeChannel) flow.get("ch"), "complete");
    }

    /** @return new non-empty hints (a log prefix, as Spring's callers pass) */
    public static Map<String, Object> hints() {
        return Hints.from(Hints.LOG_PREFIX_HINT, "[1] ");
    }

    /** @return the empty hints map */
    public static Map<String, Object> noHints() {
        return Hints.none();
    }

    /** @return a Reactor context with one entry (an observation), or none */
    private static Map<String, Object> context(boolean context) {
        return context ? Collections.<String, Object>singletonMap("micrometer.observation", "obs")
            : Collections.<String, Object>emptyMap();
    }

    /** @return an encoder: {@code j2} (Jackson 2) or {@code j3} (Jackson 3) */
    public static Encoder<Object> encoder(String kind, boolean context) {
        return "j3".equals(kind) ? new JacksonJsonEncoder(context(context)) : new Jackson2JsonEncoder(context(context));
    }

    /**
     * The generic writer's {@code write} of {@code body} (a {@code List}: a {@code Flux} of its elements; else a
     * {@code Mono}) as {@code contentType} into {@code message}; nothing is encoded before {@link #run}.
     *
     * @return the write (a {@code Mono})
     */
    public static Object write(Object message, String encoder, boolean context, String contentType, Object body,
                               Map<String, Object> hints) {
        Object publisher = body instanceof List ? Flux.just(((List<?>) body).toArray()) : Mono.just(body);
        return new EncoderHttpMessageWriter<Object>(encoder(encoder, context)).write(
            (org.reactivestreams.Publisher<?>) publisher, ResolvableType.forClass(Object.class), MediaType.parseMediaType(contentType),
            (ReactiveHttpOutputMessage) message, hints);
    }

    /**
     * The generic reader's {@code readMono} of a JSON request body {@code body} from the flow's request; nothing is
     * decoded before {@link #run}.
     *
     * @return the read (a {@code Mono})
     */
    public static Object readMono(Map<String, Object> flow, boolean context, String body, Map<String, Object> hints) {
        ServerHttpRequest req = (ServerHttpRequest) flow.get("request");
        req.getHeaders().set("Content-Type", "application/json");
        ReactorServerHttpRequest base = (ReactorServerHttpRequest) flow.get("base");
        base.setBody(Flux.just((DataBuffer) new DefaultDataBuffer(body.getBytes(StandardCharsets.UTF_8))));
        return new DecoderHttpMessageReader<Object>(new Jackson2JsonDecoder(context(context)))
            .readMono(ResolvableType.forClass(Object.class), (ReactiveHttpInputMessage) req, hints);
    }

    /** A decoder's per-value {@code decode} of {@code body} with {@code hints}, as a codec used outside HTTP. */
    public static Object decodeValue(String body, Map<String, Object> hints) {
        Decoder<Object> d = new Jackson2JsonDecoder();
        return d.decode(new DefaultDataBuffer(body.getBytes(StandardCharsets.UTF_8)),
            ResolvableType.forClass(Object.class), null, hints);
    }

    /** A {@code String} body decoded through the interface: the bridge method calls the {@code String} one. */
    public static Object decodeString(String body, Map<String, Object> hints) {
        Decoder<?> d = new StringDecoder();
        return d.decode(new DefaultDataBuffer(body.getBytes(StandardCharsets.UTF_8)),
            ResolvableType.forClass(String.class), null, hints);
    }

    /**
     * Subscribes to a write or read and waits for it.
     *
     * @return what it emitted; an error is returned as it is
     */
    @SuppressWarnings("unchecked")
    public static Object run(Object mono) {
        final Object[] ret = new Object[1];
        ((Mono<Object>) mono).subscribe(new CoreSubscriber<Object>() {
            @Override
            public void onSubscribe(org.reactivestreams.Subscription s) {
            }

            @Override
            public void onNext(Object o) {
                ret[0] = o;
            }

            @Override
            public void onError(Throwable t) {
                ret[0] = t;
            }

            @Override
            public void onComplete() {
            }
        });
        return ret[0];
    }

    /**
     * A WebClient {@code POST} whose JSON body {@code value} {@code encoder} writes at the attempt; the attempt is
     * made here, the response head is the test's ({@link WebClientScenarios#respond}).
     */
    public static Map<String, Object> client(String encoder, boolean context, Object value) {
        Map<String, Object> flow = new ConcurrentHashMap<String, Object>();
        ReactorClientHttpConnector connector = new ReactorClientHttpConnector();
        ClientRequest req = new DefaultClientRequestBuilder(HttpMethod.valueOf("POST"),
            URI.create("http://localhost:8080/codecs/echo")).body(value, encoder(encoder, context)).build();
        flow.put("request", req);
        ExchangeFunctions.create(connector).exchange(req).subscribe(new CoreSubscriber<Object>() {
            @Override
            public void onSubscribe(org.reactivestreams.Subscription s) {
            }

            @Override
            public void onNext(Object o) {
            }

            @Override
            public void onError(Throwable t) {
                flow.put("error", t);
            }

            @Override
            public void onComplete() {
            }
        });
        flow.put("connect", connector.lastConnect());
        WebClientScenarios.attempt(flow);
        return flow;
    }

    /** The response head of the client flow: the client Span ends. */
    public static void respond(Map<String, Object> flow) {
        WebClientScenarios.respond(flow, 200, "HTTP/1.1", null);
    }

    /** Writes one more body into the request of the flow's last attempt (its Span may have ended). */
    public static Object encodeAgain(Map<String, Object> flow) {
        return run(write(new ReactorClientHttpRequest(HttpMethod.valueOf("POST"),
            URI.create("http://localhost:8080/codecs/echo"), WebClientScenarios.ops(flow)), "j2", false,
            "application/json", "a", hints()));
    }
}
