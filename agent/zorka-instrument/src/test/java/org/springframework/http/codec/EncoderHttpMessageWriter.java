package org.springframework.http.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Encoder;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ReactiveHttpOutputMessage;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * Fake of spring-web's {@code EncoderHttpMessageWriter}: the generic {@code write} sets the {@code Content-Type},
 * calls {@code encode} with the hints unchanged, and returns the write of the encoded buffers, which runs the
 * encoder's per-value work when subscribed (as {@code writeWith} does) or blocked. The server variant merges its
 * hints into a new map and calls the generic one.
 */
public class EncoderHttpMessageWriter<T> {

    private final Encoder<T> encoder;

    public EncoderHttpMessageWriter(Encoder<T> encoder) {
        this.encoder = encoder;
    }

    public Mono<Void> write(Publisher<? extends T> inputStream, ResolvableType elementType, MediaType mediaType,
                            ReactiveHttpOutputMessage message, Map<String, Object> hints) {
        if (mediaType != null) {
            message.getHeaders().setContentType(mediaType);
        }
        final Flux<DataBuffer> body = encoder.encode(inputStream, DefaultDataBufferFactory.sharedInstance,
            elementType, mediaType, hints);
        return new Mono<Void>() {
            @Override
            public void subscribe(CoreSubscriber<? super Void> actual) {
                body.subscribe(new CoreSubscriber<DataBuffer>() {
                    @Override
                    public void onSubscribe(org.reactivestreams.Subscription s) {
                    }

                    @Override
                    public void onNext(DataBuffer b) {
                    }

                    @Override
                    public void onError(Throwable t) {
                        actual.onError(t);
                    }

                    @Override
                    public void onComplete() {
                        actual.onComplete();
                    }
                });
            }

            @Override
            public Void block() {
                final Throwable[] err = new Throwable[1];
                subscribe(new CoreSubscriber<Void>() {
                    @Override
                    public void onSubscribe(org.reactivestreams.Subscription s) {
                    }

                    @Override
                    public void onNext(Void v) {
                    }

                    @Override
                    public void onError(Throwable t) {
                        err[0] = t;
                    }

                    @Override
                    public void onComplete() {
                    }
                });
                if (err[0] instanceof RuntimeException) {
                    throw (RuntimeException) err[0];
                }
                return null;
            }
        };
    }

    public Mono<Void> write(Publisher<? extends T> inputStream, ResolvableType actualType, ResolvableType elementType,
                            MediaType mediaType, ServerHttpRequest request, ServerHttpResponse response,
                            Map<String, Object> hints) {
        Map<String, Object> merged = new HashMap<String, Object>(hints);
        merged.put("encodeHint", "server");
        return write(inputStream, elementType, mediaType, response, merged);
    }
}
