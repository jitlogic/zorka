package com.example.rsocketapp;

import io.rsocket.Payload;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** An application subscriber that records the signals it gets and can cancel. */
public final class Signals<T> implements CoreSubscriber<T> {

    final List<String> signals = Collections.synchronizedList(new ArrayList<String>());
    final List<Payload> received = Collections.synchronizedList(new ArrayList<Payload>());
    private final boolean throwOnSubscribe;
    volatile Subscription subscription;

    Signals(boolean throwOnSubscribe) {
        this.throwOnSubscribe = throwOnSubscribe;
    }

    @Override
    public void onSubscribe(Subscription s) {
        subscription = s;
        if (throwOnSubscribe) {
            throw new IllegalStateException("subscriber failed");
        }
        s.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(T t) {
        if (t instanceof Payload) {
            Payload p = (Payload) t;
            signals.add("next " + p.getDataUtf8());
            received.add(p);
        } else {
            signals.add("next");
        }
    }

    @Override
    public void onError(Throwable t) {
        signals.add("error " + t.getClass().getSimpleName());
    }

    @Override
    public void onComplete() {
        signals.add("complete");
    }

    void cancel() {
        subscription.cancel();
    }
}
