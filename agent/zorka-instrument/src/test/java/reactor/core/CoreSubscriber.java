package reactor.core;

import org.reactivestreams.Subscription;

/** Fake of Reactor's {@code CoreSubscriber} for the {@code libs/rsocket} tests. */
public interface CoreSubscriber<T> {
    void onSubscribe(Subscription s);

    void onNext(T t);

    void onError(Throwable t);

    void onComplete();
}
