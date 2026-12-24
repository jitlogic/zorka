package io.asyncer.r2dbc.mysql.internal.util;

import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

import java.util.concurrent.atomic.AtomicBoolean;

/** Fake of the subscriber that turns a cancel into a drain. */
class DiscardOnCancelSubscriber<T> extends AtomicBoolean implements CoreSubscriber<T>, Subscription {

    private final CoreSubscriber<? super T> actual;
    private Subscription s;

    DiscardOnCancelSubscriber(CoreSubscriber<? super T> actual) {
        this.actual = actual;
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
            s.request(Long.MAX_VALUE);
        }
    }
}
