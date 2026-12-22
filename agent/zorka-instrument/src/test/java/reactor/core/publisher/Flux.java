package reactor.core.publisher;

import reactor.core.CoreSubscriber;

/** Fake of Reactor's {@code Flux}: only the subscription its operators end in. */
public abstract class Flux<T> implements org.reactivestreams.Publisher<T> {

    /** @return a Flux that emits {@code values} in order and completes on subscribe */
    @SafeVarargs
    public static <T> Flux<T> just(final T... values) {
        return new Flux<T>() {
            @Override
            public void subscribe(CoreSubscriber<? super T> actual) {
                for (T v : values) {
                    actual.onNext(v);
                }
                actual.onComplete();
            }
        };
    }

    public abstract void subscribe(CoreSubscriber<? super T> actual);
}
