package org.springframework.web.reactive.function.client;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.reactive.ClientHttpRequest;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.List;

/**
 * Test stub under Spring's name: builds a {@code BodyInserterRequest}, whose {@code writeTo} copies the request's
 * headers into the client request (absent ones only) and returns the lazy commit, as in Spring.
 */
public final class DefaultClientRequestBuilder {

    private final HttpMethod method;
    private final URI url;
    private final HttpHeaders headers = new HttpHeaders();

    public DefaultClientRequestBuilder(HttpMethod method, URI url) {
        this.method = method;
        this.url = url;
    }

    public DefaultClientRequestBuilder header(String name, String value) {
        headers.set(name, value);
        return this;
    }

    private Object body;
    private org.springframework.core.codec.Encoder<Object> encoder;

    /** A JSON body written by {@code encoder} through {@code EncoderHttpMessageWriter}, as a body inserter does. */
    public DefaultClientRequestBuilder body(Object value, org.springframework.core.codec.Encoder<Object> encoder) {
        this.body = value;
        this.encoder = encoder;
        return this;
    }

    public ClientRequest build() {
        return new BodyInserterRequest(method, url, headers, body, encoder);
    }

    private static class BodyInserterRequest implements ClientRequest {

        private final HttpMethod method;
        private final URI url;
        private final HttpHeaders headers;
        private final Object body;
        private final org.springframework.core.codec.Encoder<Object> encoder;

        BodyInserterRequest(HttpMethod method, URI url, HttpHeaders headers, Object body,
                            org.springframework.core.codec.Encoder<Object> encoder) {
            this.method = method;
            this.url = url;
            this.headers = headers;
            this.body = body;
            this.encoder = encoder;
        }

        @Override
        public HttpMethod method() {
            return method;
        }

        @Override
        public URI url() {
            return url;
        }

        @Override
        public HttpHeaders headers() {
            return headers;
        }

        @Override
        public Mono<Void> writeTo(ClientHttpRequest request, ExchangeStrategies strategies) {
            final HttpHeaders requestHeaders = request.getHeaders();
            headers.forEach((String name, List<String> values) -> {
                if (requestHeaders.getFirst(name) == null) {
                    requestHeaders.set(name, values.get(0));
                }
            });
            if (body == null) {
                return request.setComplete();
            }
            final Mono<Void> write = new org.springframework.http.codec.EncoderHttpMessageWriter<Object>(encoder)
                .write(Mono.just(body), org.springframework.core.ResolvableType.forClass(Object.class),
                    org.springframework.http.MediaType.parseMediaType("application/json"), request,
                    org.springframework.core.codec.Hints.from(org.springframework.core.codec.Hints.LOG_PREFIX_HINT,
                        "[c1] "));
            final Mono<Void> commit = request.setComplete();
            return new Mono<Void>() {
                @Override
                public void subscribe(reactor.core.CoreSubscriber<? super Void> actual) {
                    block();
                }

                @Override
                public Void block() {
                    write.block();
                    return commit.block();
                }
            };
        }
    }
}
