package com.example.webclient;

import org.springframework.http.HttpHeaders;
import org.springframework.http.client.reactive.ClientHttpRequest;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

/** An application's reactive request that fails every access the Probes make: headers that refuse writes, no native request. */
public final class HostileRequest implements ClientHttpRequest {

    private final HttpHeaders headers = new HttpHeaders() {
        @Override
        public void set(String name, String value) {
            throw new UnsupportedOperationException("read-only headers");
        }
    };

    @Override
    public HttpHeaders getHeaders() {
        return headers;
    }

    @Override
    public <T> T getNativeRequest() {
        throw new IllegalStateException("no native request");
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
