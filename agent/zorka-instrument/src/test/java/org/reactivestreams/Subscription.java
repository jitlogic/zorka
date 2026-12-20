package org.reactivestreams;

/** Fake of reactive-streams' {@code Subscription} for the {@code libs/rsocket} tests. */
public interface Subscription {
    void request(long n);

    void cancel();
}
