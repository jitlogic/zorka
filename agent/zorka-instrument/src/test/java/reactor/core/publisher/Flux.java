package reactor.core.publisher;

import reactor.core.CoreSubscriber;

/** Fake of Reactor's {@code Flux}: only the subscription its operators end in. */
public abstract class Flux<T> {
    public abstract void subscribe(CoreSubscriber<? super T> actual);
}
