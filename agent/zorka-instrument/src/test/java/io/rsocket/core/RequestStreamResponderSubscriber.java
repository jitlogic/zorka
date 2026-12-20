package io.rsocket.core;

import io.netty.buffer.ByteBuf;
import io.rsocket.Payload;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

/** Fake of rsocket-core's {@code RequestStreamResponderSubscriber}: sends the handler's items. */
final class RequestStreamResponderSubscriber implements CoreSubscriber<Payload>, ResponderFrameHandler {

    final int streamId;
    final long firstRequest;
    final RequesterResponderSupport requesterResponderSupport;
    Subscription s;
    boolean done;

    public RequestStreamResponderSubscriber(int streamId, long firstRequest,
                                            RequesterResponderSupport requesterResponderSupport) {
        this.streamId = streamId;
        this.firstRequest = firstRequest;
        this.requesterResponderSupport = requesterResponderSupport;
    }

    @Override
    public void onSubscribe(Subscription subscription) {
        this.s = subscription;
        subscription.request(firstRequest);
    }

    @Override
    public void onNext(Payload p) {
        if (done) {
            p.release();
            return;
        }
        requesterResponderSupport.send(streamId, "NEXT", p);
    }

    @Override
    public void onError(Throwable t) {
        if (done) {
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        requesterResponderSupport.sendFrame(streamId, "ERROR");
    }

    @Override
    public void onComplete() {
        if (done) {
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        requesterResponderSupport.sendFrame(streamId, "COMPLETE");
    }

    @Override
    public final void handleCancel() {
        if (done) {
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        if (s != null) {
            s.cancel();
        }
    }

    @Override
    public void handleNext(ByteBuf followingFrame, boolean hasFollows, boolean isLastPayload) {
        // request-n frames are not modelled
    }
}
