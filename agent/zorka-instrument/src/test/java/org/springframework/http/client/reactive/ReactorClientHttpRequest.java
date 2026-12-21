package org.springframework.http.client.reactive;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClientRequest;

import java.net.URI;
import java.util.List;

/**
 * Test stub under Spring's name: Spring's headers of its own, copied into the Reactor Netty request at commit
 * ({@code applyHeaders}), as Spring does.
 */
public class ReactorClientHttpRequest implements ClientHttpRequest {

    private final HttpMethod method;
    private final URI uri;
    private final HttpClientRequest request;
    private final HttpHeaders headers = new HttpHeaders();

    public ReactorClientHttpRequest(HttpMethod method, URI uri, HttpClientRequest request) {
        this.method = method;
        this.uri = uri;
        this.request = request;
    }

    @Override
    public HttpHeaders getHeaders() {
        return headers;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getNativeRequest() {
        return (T) request;
    }

    protected void applyHeaders() {
        headers.forEach((String name, List<String> values) -> request.requestHeaders().set(name, values.get(0)));
    }

    @Override
    public Mono<Void> setComplete() {
        return new Mono<Void>() {
            @Override
            public void subscribe(CoreSubscriber<? super Void> actual) {
                block();
            }

            @Override
            public Void block() {
                applyHeaders();
                return null;
            }
        };
    }
}
