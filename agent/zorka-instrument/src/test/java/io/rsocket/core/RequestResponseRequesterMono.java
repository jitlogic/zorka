package io.rsocket.core;

import io.rsocket.Payload;
import io.rsocket.frame.FrameType;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

/** Fake of rsocket-core's {@code RequestResponseRequesterMono}: sends its payload on the first request. */
final class RequestResponseRequesterMono extends Mono<Payload> implements Subscription, RequesterFrameHandler {

    final Payload payload;
    final RequesterResponderSupport requesterResponderSupport;

    CoreSubscriber<? super Payload> actual;
    int streamId;
    boolean sent;
    boolean done;

    RequestResponseRequesterMono(Payload payload, RequesterResponderSupport requesterResponderSupport) {
        this.payload = payload;
        this.requesterResponderSupport = requesterResponderSupport;
    }

    @Override
    public void subscribe(CoreSubscriber<? super Payload> actual) {
        if (this.actual != null || done) {
            Rejected.error(actual, new IllegalStateException("RequestResponseMono allows only a single Subscriber"));
            return;
        }
        if (payload.getData().remaining() > requesterResponderSupport.maxFrameLength) {
            done = true;
            payload.release();
            Rejected.error(actual, new IllegalArgumentException("The payload is too big to be send as a single frame"));
            return;
        }
        this.actual = actual;
        actual.onSubscribe(this);
    }

    @Override
    public final void request(long n) {
        if (sent || done) {
            return;
        }
        sent = true;
        sendFirstPayload(payload);
    }

    void sendFirstPayload(Payload p) {
        int id;
        try {
            id = requesterResponderSupport.addAndGetNextStreamId(this);
            streamId = id;
        } catch (Throwable t) {
            done = true;
            p.release();
            actual.onError(RSocketRequester.unwrap(t));
            return;
        }
        try {
            SendUtils.sendReleasingPayload(id, FrameType.REQUEST_RESPONSE, 0, p, requesterResponderSupport, null, true);
        } catch (Throwable t) {
            done = true;
            requesterResponderSupport.remove(id, this);
            actual.onError(t);
        }
    }

    @Override
    public final void cancel() {
        if (done) {
            return;
        }
        done = true;
        if (sent) {
            requesterResponderSupport.remove(streamId, this);
            requesterResponderSupport.sendFrame(streamId, "CANCEL");
        } else {
            payload.release();
        }
    }

    @Override
    public final void handlePayload(Payload value) {
        if (done) {
            value.release();
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        actual.onNext(value);
        actual.onComplete();
    }

    @Override
    public final void handleComplete() {
        if (done) {
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        actual.onComplete();
    }

    @Override
    public final void handlePermitError(Throwable cause) {
        done = true;
        payload.release();
        actual.onError(cause);
    }

    @Override
    public final void handleError(Throwable cause) {
        if (done) {
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        actual.onError(cause);
    }
}
