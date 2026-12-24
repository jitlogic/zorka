package io.r2dbc.mssql.util;

import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicBoolean;

/** Fake with the members of 1.0.2 to 1.0.7: a cancel makes it drop the signals, and never reaches the source. */
class FluxDiscardOnCancel<T> extends Flux<T> {

    private final Flux<T> source;
    private final Runnable cancelConsumer;

    FluxDiscardOnCancel(Flux<T> source, Runnable cancelConsumer) {
        this.source = source;
        this.cancelConsumer = cancelConsumer;
    }

    @Override
    public void subscribe(CoreSubscriber<? super T> actual) {
        source.subscribe(new FluxDiscardOnCancelSubscriber<T>(actual, cancelConsumer));
    }

    static class FluxDiscardOnCancelSubscriber<T> extends AtomicBoolean implements CoreSubscriber<T>, Subscription {

        private final CoreSubscriber<? super T> actual;
        private final Runnable cancelConsumer;
        private Subscription s;

        FluxDiscardOnCancelSubscriber(CoreSubscriber<? super T> actual, Runnable cancelConsumer) {
            this.actual = actual;
            this.cancelConsumer = cancelConsumer;
        }

        @Override
        public void onSubscribe(Subscription s) {
            this.s = s;
            actual.onSubscribe(this);
        }

        @Override
        public void onNext(T t) {
            if (!get()) {
                actual.onNext(t);
            }
        }

        @Override
        public void onError(Throwable t) {
            if (!get()) {
                actual.onError(t);
            }
        }

        @Override
        public void onComplete() {
            if (!get()) {
                actual.onComplete();
            }
        }

        @Override
        public void request(long n) {
            s.request(n);
        }

        @Override
        public void cancel() {
            if (compareAndSet(false, true)) {
                cancelConsumer.run();
                s.request(Long.MAX_VALUE);
            }
        }
    }
}
