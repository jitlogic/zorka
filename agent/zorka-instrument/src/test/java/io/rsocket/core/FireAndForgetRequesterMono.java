package io.rsocket.core;

import io.rsocket.Payload;
import io.rsocket.frame.FrameType;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

/** Fake of rsocket-core's {@code FireAndForgetRequesterMono}: sends the frame and completes inside {@code subscribe}. */
final class FireAndForgetRequesterMono extends Mono<Void> implements Subscription {

    final Payload payload;
    final RequesterResponderSupport requesterResponderSupport;
    boolean subscribed;
    boolean done;

    FireAndForgetRequesterMono(Payload payload, RequesterResponderSupport requesterResponderSupport) {
        this.payload = payload;
        this.requesterResponderSupport = requesterResponderSupport;
    }

    @Override
    public void subscribe(CoreSubscriber<? super Void> actual) {
        if (subscribed) {
            Rejected.error(actual, new IllegalStateException("FireAndForgetMono allows only a single Subscriber"));
            return;
        }
        subscribed = true;
        actual.onSubscribe(this);
        Payload p = payload;
        if (p.getData().remaining() > requesterResponderSupport.maxFrameLength) {
            done = true;
            p.release();
            actual.onError(new IllegalArgumentException("The payload is too big to be send as a single frame"));
            return;
        }
        int streamId;
        try {
            streamId = requesterResponderSupport.getNextStreamId();
        } catch (Throwable t) {
            done = true;
            p.release();
            actual.onError(RSocketRequester.unwrap(t));
            return;
        }
        if (done) {
            p.release();
            return;
        }
        try {
            SendUtils.sendReleasingPayload(streamId, FrameType.REQUEST_FNF, 0, p, requesterResponderSupport, null, true);
        } catch (Throwable t) {
            done = true;
            actual.onError(t);
            return;
        }
        done = true;
        actual.onComplete();
    }

    /** As rsocket-core's: sends the frame without {@code subscribe}; failures are thrown. */
    @Override
    public Void block() {
        if (subscribed) {
            throw new IllegalStateException("FireAndForgetMono allows only a single Subscriber");
        }
        subscribed = true;
        Payload p = payload;
        if (p.getData().remaining() > requesterResponderSupport.maxFrameLength) {
            done = true;
            p.release();
            throw new IllegalArgumentException("The payload is too big to be send as a single frame");
        }
        int streamId;
        try {
            streamId = requesterResponderSupport.getNextStreamId();
        } catch (Throwable t) {
            done = true;
            p.release();
            throw t instanceof RuntimeException ? (RuntimeException) t : new IllegalStateException(t);
        }
        SendUtils.sendReleasingPayload(streamId, FrameType.REQUEST_FNF, 0, p, requesterResponderSupport, null, true);
        done = true;
        return null;
    }

    @Override
    public Void block(java.time.Duration timeout) {
        return block();
    }

    @Override
    public void request(long n) {
        // no ops
    }

    @Override
    public void cancel() {
        done = true;
    }
}
