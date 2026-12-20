package io.rsocket.core;

import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

/** A publisher of one error (Reactor's {@code Mono.error}). */
final class ErrorMono<T> extends Mono<T> {
    private final Throwable error;

    ErrorMono(Throwable error) {
        this.error = error;
    }

    @Override
    public void subscribe(CoreSubscriber<? super T> actual) {
        actual.onSubscribe(new Subscription() {
            @Override
            public void request(long n) {
            }

            @Override
            public void cancel() {
            }
        });
        actual.onError(error);
    }
}
