package reactor.core.publisher;

import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Fake of Reactor's {@code Flux}: the subscription its operators end in, and the few operators the R2DBC driver fakes
 * need, each with the order of signals of the real one.
 */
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

    /** Runs the emitter with a new sink on every subscribe, on the subscribing thread. */
    public static <T> Flux<T> create(final Consumer<? super FluxSink<T>> emitter) {
        return new Flux<T>() {
            @Override
            public void subscribe(CoreSubscriber<? super T> actual) {
                CreateSink<T> sink = new CreateSink<T>(actual);
                actual.onSubscribe(sink);
                emitter.accept(sink);
            }
        };
    }

    /** Makes the real publisher on every subscribe. */
    public static <T> Flux<T> defer(final Supplier<? extends Flux<T>> supplier) {
        return new Flux<T>() {
            @Override
            public void subscribe(CoreSubscriber<? super T> actual) {
                supplier.get().subscribe(actual);
            }
        };
    }

    /** Another object with the same signals, as {@code doOnDiscard} makes one. */
    public final Flux<T> wrapped() {
        final Flux<T> source = this;
        return new Flux<T>() {
            @Override
            public void subscribe(CoreSubscriber<? super T> actual) {
                source.subscribe(actual);
            }
        };
    }

    /** As the real one, it cancels the source before it passes an error of the handler on. */
    public final <R> Flux<R> handle(final BiConsumer<? super T, SynchronousSink<R>> handler) {
        final Flux<T> source = this;
        return new Flux<R>() {
            @Override
            public void subscribe(CoreSubscriber<? super R> actual) {
                source.subscribe(new HandleSubscriber<T, R>(actual, handler));
            }
        };
    }

    private static final class CreateSink<T> implements FluxSink<T>, Subscription {
        private final CoreSubscriber<? super T> actual;
        private volatile boolean cancelled;

        CreateSink(CoreSubscriber<? super T> actual) {
            this.actual = actual;
        }

        @Override
        public void next(T t) {
            if (!cancelled) {
                actual.onNext(t);
            }
        }

        @Override
        public void complete() {
            if (!cancelled) {
                cancelled = true;
                actual.onComplete();
            }
        }

        @Override
        public void error(Throwable e) {
            if (!cancelled) {
                cancelled = true;
                actual.onError(e);
            }
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public void request(long n) {
        }

        @Override
        public void cancel() {
            cancelled = true;
        }
    }

    private static final class HandleSubscriber<T, R> implements CoreSubscriber<T>, SynchronousSink<R> {
        private final CoreSubscriber<? super R> actual;
        private final BiConsumer<? super T, SynchronousSink<R>> handler;
        private Subscription s;
        private boolean done;

        HandleSubscriber(CoreSubscriber<? super R> actual, BiConsumer<? super T, SynchronousSink<R>> handler) {
            this.actual = actual;
            this.handler = handler;
        }

        @Override
        public void onSubscribe(Subscription s) {
            this.s = s;
            actual.onSubscribe(s);
        }

        @Override
        public void onNext(T t) {
            if (!done) {
                handler.accept(t, this);
            }
        }

        @Override
        public void onError(Throwable t) {
            if (!done) {
                done = true;
                actual.onError(t);
            }
        }

        @Override
        public void onComplete() {
            if (!done) {
                done = true;
                actual.onComplete();
            }
        }

        @Override
        public void next(R r) {
            actual.onNext(r);
        }

        @Override
        public void error(Throwable e) {
            if (s != null) {
                s.cancel();
            }
            onError(e);
        }
    }
}
