package io.rsocket.core;

import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

/** As Reactor's {@code Operators.error}: a subscriber refused before it got the publisher's subscription. */
final class Rejected implements Subscription {

    private static final Rejected EMPTY = new Rejected();

    private Rejected() {
    }

    static void error(CoreSubscriber<?> s, Throwable e) {
        s.onSubscribe(EMPTY);
        s.onError(e);
    }

    @Override
    public void request(long n) {
        // empty
    }

    @Override
    public void cancel() {
        // empty
    }
}
