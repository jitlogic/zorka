package org.springframework.http.client.reactive;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.function.Function;

/**
 * Test stub under Spring's name: a connector that is not Reactor Netty's. On subscribe its connect Mono writes the
 * request (the callback, then the commit) into a request of its own, then completes with {@code "response"} or fails
 * with the given error; no Reactor Netty code runs.
 */
public class JdkClientHttpConnector implements ClientHttpConnector {

    private final Throwable error;
    private volatile Request last;

    public JdkClientHttpConnector(Throwable error) {
        this.error = error;
    }

    @Override
    public Mono<Object> connect(HttpMethod method, URI uri,
                                final Function<? super ClientHttpRequest, Mono<Void>> callback) {
        return new Mono<Object>() {
            @Override
            public void subscribe(CoreSubscriber<? super Object> actual) {
                Request r = new Request();
                last = r;
                callback.apply(r).block();
                if (error != null) {
                    actual.onError(error);
                } else {
                    actual.onNext("response");
                    actual.onComplete();
                }
            }
        };
    }

    /** @return the headers of the last request written (tests only), or null */
    public HttpHeaders lastHeaders() {
        return last != null ? last.headers : null;
    }

    static final class Request implements ClientHttpRequest {

        final HttpHeaders headers = new HttpHeaders();

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T getNativeRequest() {
            return (T) this;
        }

        @Override
        public Mono<Void> setComplete() {
            return new Mono<Void>() {
                @Override
                public void subscribe(CoreSubscriber<? super Void> actual) {
                }

                @Override
                public Void block() {
                    return null;
                }
            };
        }
    }
}
