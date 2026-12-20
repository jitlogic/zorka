package io.rsocket.core;

import io.netty.buffer.ByteBuf;
import io.rsocket.Payload;
import io.rsocket.RSocket;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

/** Fake of rsocket-core's {@code RequestResponseResponderSubscriber}: sends the handler's one answer. */
final class RequestResponseResponderSubscriber implements CoreSubscriber<Payload>, ResponderFrameHandler {

    final int streamId;
    final RequesterResponderSupport requesterResponderSupport;
    final RSocket handler;
    ByteBuf frames;
    Subscription s;
    boolean done;

    public RequestResponseResponderSubscriber(int streamId, ByteBuf firstFrame,
                                              RequesterResponderSupport requesterResponderSupport, RSocket handler) {
        this.streamId = streamId;
        this.requesterResponderSupport = requesterResponderSupport;
        this.handler = handler;
        this.frames = firstFrame;
    }

    public RequestResponseResponderSubscriber(int streamId, RequesterResponderSupport requesterResponderSupport) {
        this.streamId = streamId;
        this.requesterResponderSupport = requesterResponderSupport;
        this.handler = null;
    }

    @Override
    public void onSubscribe(Subscription subscription) {
        this.s = subscription;
        subscription.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(Payload p) {
        if (done) {
            if (p != null) {
                p.release();
            }
            return;
        }
        done = true;
        requesterResponderSupport.remove(streamId, this);
        if (p == null) {
            requesterResponderSupport.sendFrame(streamId, "COMPLETE");
        } else {
            requesterResponderSupport.send(streamId, "NEXT_COMPLETE", p);
        }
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
        onNext(null);
    }

    @Override
    public void handleCancel() {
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
        if (!hasFollows) {
            Payload payload = (Payload) followingFrame.payload();
            frames = null;
            handler.requestResponse(payload).subscribe(this);
        }
    }
}
