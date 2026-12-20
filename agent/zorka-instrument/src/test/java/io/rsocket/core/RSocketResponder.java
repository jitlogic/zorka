package io.rsocket.core;

import io.netty.buffer.ByteBuf;
import io.rsocket.Payload;
import io.rsocket.RSocket;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Fake of rsocket-core's {@code RSocketResponder}: dispatches request frames to the application's handler in the order
 * of rsocket-core 1.1 (subscriber constructed, payload decoded and passed to {@code requestResponse}, result
 * subscribed by the subscriber; fire-and-forget without a request interceptor uses the shared subscriber).
 */
public class RSocketResponder extends RequesterResponderSupport implements RSocket {

    private final RSocket requestHandler;
    private final boolean requestInterceptor;

    public RSocketResponder(RSocket requestHandler, boolean requestInterceptor) {
        this.requestHandler = requestHandler;
        this.requestInterceptor = requestInterceptor;
    }

    /** One inbound frame ({@code handleFrame}); {@code CANCEL} and {@code NEXT} frames go to the stream's handler. */
    public void handleFrame(int streamId, ByteBuf frame, long initialRequestN) {
        switch (frame.type()) {
            case "REQUEST_FNF":
                handleFireAndForget(streamId, frame);
                break;
            case "REQUEST_RESPONSE":
                handleRequestResponse(streamId, frame);
                break;
            case "REQUEST_STREAM":
                handleStream(streamId, frame, initialRequestN);
                break;
            case "CANCEL":
                ResponderFrameHandler h = (ResponderFrameHandler) get(streamId);
                if (h != null) {
                    h.handleCancel();
                }
                break;
            case "NEXT":
                ((ResponderFrameHandler) get(streamId)).handleNext(frame, frame.hasFollows(), true);
                break;
            default:
                throw new IllegalArgumentException(frame.type());
        }
    }

    static Payload decode(ByteBuf frame) {
        return (Payload) frame.payload();
    }

    final void handleFireAndForget(int streamId, ByteBuf frame) {
        if (frame.hasFollows()) {
            add(streamId, new FireAndForgetResponderSubscriber(streamId, frame, this, this));
        } else if (requestInterceptor) {
            fireAndForget(decode(frame)).subscribe(new FireAndForgetResponderSubscriber(streamId, this));
        } else {
            fireAndForget(decode(frame)).subscribe(FireAndForgetResponderSubscriber.INSTANCE);
        }
    }

    final void handleRequestResponse(int streamId, ByteBuf frame) {
        if (frame.hasFollows()) {
            add(streamId, new RequestResponseResponderSubscriber(streamId, frame, this, this));
        } else {
            RequestResponseResponderSubscriber subscriber = new RequestResponseResponderSubscriber(streamId, this);
            if (this.add(streamId, subscriber)) {
                this.requestResponse(decode(frame)).subscribe(subscriber);
            }
        }
    }

    final void handleStream(int streamId, ByteBuf frame, long initialRequestN) {
        RequestStreamResponderSubscriber subscriber =
            new RequestStreamResponderSubscriber(streamId, initialRequestN, this);
        if (this.add(streamId, subscriber)) {
            this.requestStream(decode(frame)).subscribe(subscriber);
        }
    }

    @Override
    public Mono<Void> fireAndForget(Payload payload) {
        try {
            return requestHandler.fireAndForget(payload);
        } catch (Throwable t) {
            return new ErrorMono<Void>(t);
        }
    }

    @Override
    public Mono<Payload> requestResponse(Payload payload) {
        try {
            return requestHandler.requestResponse(payload);
        } catch (Throwable t) {
            return new ErrorMono<Payload>(t);
        }
    }

    @Override
    public Flux<Payload> requestStream(Payload payload) {
        return requestHandler.requestStream(payload);
    }
}
