package reactor.core.publisher;

import reactor.core.CoreSubscriber;

/** Fake of Reactor's {@code Mono}: only the subscription its operators end in. */
public abstract class Mono<T> implements org.reactivestreams.Publisher<T> {

    /** @return a Mono that emits {@code value} and completes on subscribe */
    public static <T> Mono<T> just(final T value) {
        return new Mono<T>() {
            @Override
            public void subscribe(CoreSubscriber<? super T> actual) {
                actual.onNext(value);
                actual.onComplete();
            }
        };
    }

    public abstract void subscribe(CoreSubscriber<? super T> actual);

    /** Subscribes and waits for the value; publishers that need it override it. */
    public T block() {
        throw new UnsupportedOperationException("block");
    }

    public T block(java.time.Duration timeout) {
        return block();
    }
}
