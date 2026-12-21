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

    public ClientRequest build() {
        return new BodyInserterRequest(method, url, headers);
    }

    private static class BodyInserterRequest implements ClientRequest {

        private final HttpMethod method;
        private final URI url;
        private final HttpHeaders headers;

        BodyInserterRequest(HttpMethod method, URI url, HttpHeaders headers) {
            this.method = method;
            this.url = url;
            this.headers = headers;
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
            return request.setComplete();
        }
    }
}
