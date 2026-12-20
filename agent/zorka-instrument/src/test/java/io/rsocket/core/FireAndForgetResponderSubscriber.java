package io.rsocket.core;

import io.netty.buffer.ByteBuf;
import io.rsocket.Payload;
import io.rsocket.RSocket;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;

/**
 * Fake of rsocket-core's {@code FireAndForgetResponderSubscriber}: one shared instance subscribes to every handler
 * result unless a request interceptor is configured; errors are only logged.
 */
final class FireAndForgetResponderSubscriber implements CoreSubscriber<Void>, ResponderFrameHandler {

    static final FireAndForgetResponderSubscriber INSTANCE = new FireAndForgetResponderSubscriber();

    final int streamId;
    final RequesterResponderSupport requesterResponderSupport;
    final RSocket handler;

    private FireAndForgetResponderSubscriber() {
        this.streamId = 0;
        this.requesterResponderSupport = null;
        this.handler = null;
    }

    FireAndForgetResponderSubscriber(int streamId, RequesterResponderSupport requesterResponderSupport) {
        this.streamId = streamId;
        this.requesterResponderSupport = null;
        this.handler = null;
    }

    FireAndForgetResponderSubscriber(int streamId, ByteBuf firstFrame,
                                     RequesterResponderSupport requesterResponderSupport, RSocket handler) {
        this.streamId = streamId;
        this.requesterResponderSupport = requesterResponderSupport;
        this.handler = handler;
    }

    @Override
    public void onSubscribe(Subscription s) {
        s.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(Void voidVal) {
    }

    @Override
    public void onError(Throwable t) {
        // logged and dropped
    }

    @Override
    public void onComplete() {
    }

    @Override
    public final void handleCancel() {
    }

    @Override
    public void handleNext(ByteBuf followingFrame, boolean hasFollows, boolean isLastPayload) {
        if (!hasFollows) {
            requesterResponderSupport.remove(streamId, this);
            handler.fireAndForget((Payload) followingFrame.payload()).subscribe(this);
        }
    }
}
