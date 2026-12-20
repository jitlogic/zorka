package io.rsocket.core;

import io.rsocket.Payload;
import io.rsocket.RSocket;
import io.rsocket.frame.FrameType;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Fake of rsocket-core's {@code DefaultRSocketClient} (what Spring's requester sends through): a request's payload
 * is made first and held by a {@link FlattingInner} while the connection is being made; {@link #connect} makes the
 * requester publisher of each held request, {@link #fail} fails them without one (as rsocket-core's
 * {@code FlattingInner.accept(RSocket, Throwable)} does), and a cancel before then releases the payload.
 */
public final class DefaultRSocketClient {

    private final List<FlattingInner<?>> pending = new ArrayList<FlattingInner<?>>();

    public void requestResponse(Payload payload, CoreSubscriber<? super Payload> actual) {
        FlattingInner<Payload> inner = new FlattingInner<Payload>(actual, FrameType.REQUEST_RESPONSE);
        inner.payload = payload;
        pending.add(inner);
        actual.onSubscribe(inner);
    }

    /** The connection is made: the held requests go out on it. */
    public void connect(RSocket rsocket) {
        for (FlattingInner<?> inner : drain()) {
            inner.accept(rsocket, null);
        }
    }

    /** The connection cannot be made. */
    public void fail(Throwable error) {
        for (FlattingInner<?> inner : drain()) {
            inner.accept(null, error);
        }
    }

    private List<FlattingInner<?>> drain() {
        List<FlattingInner<?>> ret = new ArrayList<FlattingInner<?>>(pending);
        pending.clear();
        return ret;
    }

    /** Holds the payload until the connection is resolved; then relays the requester publisher's signals. */
    static final class FlattingInner<T> implements CoreSubscriber<T>, Subscription, BiConsumer<RSocket, Throwable> {
        final CoreSubscriber<? super T> actual;
        final FrameType interactionType;
        volatile Payload payload;
        Subscription s;
        long requested;
        boolean cancelled;

        FlattingInner(CoreSubscriber<? super T> actual, FrameType interactionType) {
            this.actual = actual;
            this.interactionType = interactionType;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void accept(RSocket rsocket, Throwable t) {
            if (cancelled) {
                return;
            }
            Payload p = payload;
            payload = null;
            if (p == null) {
                return;
            }
            if (t != null) {
                if (p.refCnt() > 0) {
                    p.release();
                }
                onError(t);
                return;
            }
            if (interactionType == FrameType.REQUEST_RESPONSE) {
                rsocket.requestResponse(p).subscribe((CoreSubscriber<? super Payload>) this);
            } else {
                onError(new IllegalStateException("Should never happen"));
            }
        }

        @Override
        public void onSubscribe(Subscription s) {
            this.s = s;
            if (requested > 0) {
                s.request(requested);
            }
        }

        @Override
        public void onNext(T t) {
            actual.onNext(t);
        }

        @Override
        public void onError(Throwable t) {
            actual.onError(t);
        }

        @Override
        public void onComplete() {
            actual.onComplete();
        }

        @Override
        public void request(long n) {
            requested = n;
            if (s != null) {
                s.request(n);
            }
        }

        @Override
        public void cancel() {
            if (cancelled) {
                return;
            }
            cancelled = true;
            if (s != null) {
                s.cancel();
                return;
            }
            Payload p = payload;
            payload = null;
            if (p != null) {
                p.release();
            }
        }
    }
}
