package io.rsocket.core;

import io.rsocket.Payload;
import io.rsocket.frame.FrameType;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

/** Fake of rsocket-core's {@code RequestStreamRequesterFlux}: sends its payload on the first request. */
final class RequestStreamRequesterFlux extends Flux<Payload> implements Subscription, RequesterFrameHandler {

    final Payload payload;
    final RequesterResponderSupport requesterResponderSupport;

    CoreSubscriber<? super Payload> inboundSubscriber;
    int streamId;
    boolean sent;
    boolean done;

    RequestStreamRequesterFlux(Payload payload, RequesterResponderSupport requesterResponderSupport) {
        this.payload = payload;
        this.requesterResponderSupport = requesterResponderSupport;
    }

    @Override
    public void subscribe(CoreSubscriber<? super Payload> actual) {
        if (this.inboundSubscriber != null || done) {
            Rejected.error(actual, new IllegalStateException("RequestStreamFlux allows only a single Subscriber"));
            return;
        }
        if (payload.getData().remaining() > requesterResponderSupport.maxFrameLength) {
            done = true;
            payload.release();
            Rejected.error(actual, new IllegalArgumentException("The payload is too big to be send as a single frame"));
            return;
        }
        this.inboundSubscriber = actual;
        actual.onSubscribe(this);
    }

    @Override
    public final void request(long n) {
        if (sent || done) {
            return;
        }
        sent = true;
        sendFirstPayload(payload, n);
    }

    void sendFirstPayload(Payload p, long initialRequestN) {
        int id;
        try {
            id = requesterResponderSupport.addAndGetNextStreamId(this);
            streamId = id;
        } catch (Throwable t) {
            done = true;
            p.release();
            inboundSubscriber.onError(RSocketRequester.unwrap(t));
            return;
        }
        try {
            SendUtils.sendReleasingPayload(id, FrameType.REQUEST_STREAM, initialRequestN, 0, p,
                requesterResponderSupport, null, true);
        } catch (Throwable t) {
            done = true;
            requesterResponderSupport.remove(id, this);
            inboundSubscriber.onError(t);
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
    public final void handlePayload(Payload p) {
        if (done) {
            p.release();
            return;
        }
        inboundSubscriber.onNext(p);
    }

    @Override
    public final void handleComplete() {
        if (done) {
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        inboundSubscriber.onComplete();
    }

    @Override
    public final void handlePermitError(Throwable cause) {
        done = true;
        payload.release();
        inboundSubscriber.onError(cause);
    }

    @Override
    public final void handleError(Throwable cause) {
        if (done) {
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        inboundSubscriber.onError(cause);
    }
}
