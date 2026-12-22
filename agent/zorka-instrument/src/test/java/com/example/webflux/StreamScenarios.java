package com.example.webflux;

import io.netty.handler.codec.http.HttpRequest;
import org.springframework.core.codec.CharSequenceEncoder;
import org.springframework.core.codec.Encoder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ReactiveHttpOutputMessage;
import org.springframework.http.codec.AbstractJacksonEncoder;
import org.springframework.http.codec.EncoderHttpMessageWriter;
import org.springframework.http.codec.ServerSentEventHttpMessageWriter;
import org.springframework.http.codec.json.AbstractJackson2Encoder;
import org.springframework.http.server.reactive.ReactorServerHttpRequest;
import org.springframework.http.server.reactive.ReactorServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import reactor.netty.http.server.HttpServerOperations;

import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Streaming responses on the WebFlux fakes: one Reactor Netty request, whose response body is written by a codec
 * writer (the server variant of {@code write}) and encoded when the returned {@code Mono} is blocked, then one
 * terminal callback.
 *
 * <p>Spec keys: {@code writer} ({@code sse} or {@code encoder}), {@code encoder} ({@code jackson2}, {@code jackson3},
 * {@code chars}), {@code contentType}, {@code items} (a {@code List}), {@code decorate} (two response decorators),
 * {@code end} (as {@link WebFluxScenarios#end}).</p>
 */
public final class StreamScenarios {

    private StreamScenarios() {
    }

    public static Map<String, Object> stream(Map<String, Object> spec) {
        Map<String, Object> result = new ConcurrentHashMap<String, Object>();
        FakeChannel ch = new FakeChannel(8080);
        HttpRequest req = new HttpRequest("GET", "/streaming",
            new io.netty.handler.codec.http.HttpHeaders(null));
        HttpServerOperations ops = HttpServerOperations.create(ch, null, req,
            new InetSocketAddress("127.0.0.1", 50000));
        result.put("ops", ops);
        ReactorServerHttpResponse plain = new ReactorServerHttpResponse(ops);
        ServerHttpResponse resp = Boolean.TRUE.equals(spec.get("decorate"))
            ? new ServerHttpResponseDecorator(new ServerHttpResponseDecorator(plain)) : plain;
        ReactorServerHttpRequest sreq = new ReactorServerHttpRequest(ops, "/streaming");
        result.put("nativeRequest", sreq.getNativeRequest());
        result.put("nativeResponse", plain.getNativeResponse());
        Map<String, Object> hints = new HashMap<String, Object>();
        hints.put("logPrefix", "[1] ");
        Items body = new Items((List<?>) spec.get("items"));
        Object ct = spec.get("contentType");
        MediaType mt = ct != null ? MediaType.valueOf(ct.toString()) : null;
        Encoder<?> enc = encoder(String.valueOf(spec.get("encoder")));
        if ("sse".equals(spec.get("writer"))) {
            new ServerSentEventHttpMessageWriter(enc).write(body, null, null, mt, sreq, resp, hints).block();
        } else {
            new EncoderHttpMessageWriter(enc).write(body, null, null, mt, sreq, resp, hints).block();
        }
        Object end = spec.get("end");
        WebFluxScenarios.end(ops, ch, end != null ? end.toString() : "complete");
        return result;
    }

    /** {@code Hints.merge} of the given hints (spec key {@code hints}). */
    public static Map<String, Object> mergeHints(Map<String, Object> spec) {
        @SuppressWarnings("unchecked")
        Map<String, Object> hints = (Map<String, Object>) spec.get("hints");
        return org.springframework.core.codec.Hints.merge(hints, "k", "v");
    }

    /** A client request's body written by the same writers: no server request is open under it. */
    public static void clientWrite(Map<String, Object> spec) {
        final HttpHeaders headers = new HttpHeaders();
        ReactiveHttpOutputMessage message = () -> headers;
        Map<String, Object> hints = new HashMap<String, Object>();
        hints.put("logPrefix", "[c] ");
        Items body = new Items((List<?>) spec.get("items"));
        Encoder<?> enc = encoder(String.valueOf(spec.get("encoder")));
        new ServerSentEventHttpMessageWriter(enc).write(body, null, null, message, hints).block();
        new EncoderHttpMessageWriter(enc).write(body, null, MediaType.valueOf("application/x-ndjson"), message,
            hints).block();
    }

    /**
     * A streaming request whose response headers, SSE data and encoded buffers fail every read of the Probes: the
     * results are {@code encoded} (what the encoder returned for each element of an NDJSON body) and {@code thrown}
     * (what encoding {@code "fail"} threw), then the request completes.
     */
    public static Map<String, Object> hostile() {
        Map<String, Object> result = new ConcurrentHashMap<String, Object>();
        FakeChannel ch = new FakeChannel(8080);
        HttpServerOperations ops = HttpServerOperations.create(ch, null, new HttpRequest("GET", "/streaming",
            new io.netty.handler.codec.http.HttpHeaders(null)), new InetSocketAddress("127.0.0.1", 50000));
        HostileStream.HostileEncoder enc = new HostileStream.HostileEncoder();
        Map<String, Object> hints = new HashMap<String, Object>();
        hints.put("logPrefix", "[h] ");
        ReactorServerHttpResponse hostileHeaders = new ReactorServerHttpResponse(ops) {
            private final HttpHeaders headers = new HostileStream.Headers();

            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }
        };
        ReactorServerHttpRequest sreq = new ReactorServerHttpRequest(ops, "/streaming");
        new EncoderHttpMessageWriter(enc).write(new Items(java.util.Arrays.asList("x")), null, null,
            MediaType.valueOf("application/x-ndjson"), sreq, hostileHeaders, hints).block();
        ReactorServerHttpResponse resp = new ReactorServerHttpResponse(ops);
        new ServerSentEventHttpMessageWriter(enc).write(new Items(java.util.Arrays.asList(new HostileStream.Text(),
            1)), null, null, null, sreq, resp, hints).block();
        Map<String, Object> hostileHints = new HashMap<String, Object>() {
            @Override
            public int hashCode() {
                throw new IllegalStateException("hashCode");
            }

            @Override
            public boolean equals(Object o) {
                throw new IllegalStateException("equals");
            }
        };
        hostileHints.put("logPrefix", "[h] ");
        result.put("merged", org.springframework.core.codec.Hints.merge(hostileHints, "k", "v"));
        result.put("mergedKey", org.springframework.core.codec.Hints.merge(hints, "k", "v"));
        result.put("encoded", enc.encodeValue("x", null, null, null, hints));
        try {
            enc.encodeValue("fail", null, null, null, hints);
        } catch (RuntimeException e) {
            result.put("thrown", e);
        }
        WebFluxScenarios.end(ops, ch, "complete");
        return result;
    }

    private static Encoder<?> encoder(String name) {
        switch (name) {
            case "jackson3":
                return new AbstractJacksonEncoder();
            case "chars":
                return new CharSequenceEncoder();
            default:
                return new AbstractJackson2Encoder();
        }
    }
}
