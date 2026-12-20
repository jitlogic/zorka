package io.rsocket.core;

import io.rsocket.Payload;
import io.rsocket.RSocket;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Fake of rsocket-core's {@code RSocketRequester}: makes the requester publishers; the frames the responder sends back
 * reach their stream through {@link #handlePayload} and the other {@code handle*} methods, as {@code handleFrame}
 * does in rsocket-core.
 */
public class RSocketRequester extends RequesterResponderSupport implements RSocket {

    /** Why the connection ended: a request made after it fails to get a stream id (as rsocket-core's). */
    volatile Throwable terminationError;

    /** The connection ends with the given error. */
    public void terminate(Throwable error) {
        terminationError = error;
    }

    @Override
    synchronized int addAndGetNextStreamId(Object handler) {
        int id = super.addAndGetNextStreamId(handler);
        Throwable t = terminationError;
        if (t != null) {
            remove(id, handler);
            throw new Propagated(t);
        }
        return id;
    }

    @Override
    synchronized int getNextStreamId() {
        int id = super.getNextStreamId();
        Throwable t = terminationError;
        if (t != null) {
            throw new Propagated(t);
        }
        return id;
    }

    /** As Reactor's {@code Exceptions.propagate}: a checked error wrapped; {@link #unwrap} undoes it. */
    static final class Propagated extends RuntimeException {
        Propagated(Throwable cause) {
            super(cause);
        }
    }

    static Throwable unwrap(Throwable t) {
        return t instanceof Propagated ? t.getCause() : t;
    }

    @Override
    public Mono<Void> fireAndForget(Payload payload) {
        return new FireAndForgetRequesterMono(payload, this);
    }

    @Override
    public Mono<Payload> requestResponse(Payload payload) {
        return new RequestResponseRequesterMono(payload, this);
    }

    @Override
    public Flux<Payload> requestStream(Payload payload) {
        return new RequestStreamRequesterFlux(payload, this);
    }

    private RequesterFrameHandler stream(int streamId) {
        RequesterFrameHandler h = (RequesterFrameHandler) get(streamId);
        if (h == null) {
            throw new IllegalStateException("no stream " + streamId);
        }
        return h;
    }

    public void handlePayload(int streamId, Payload p) {
        stream(streamId).handlePayload(p);
    }

    public void handleComplete(int streamId) {
        stream(streamId).handleComplete();
    }

    public void handleError(int streamId, Throwable t) {
        stream(streamId).handleError(t);
    }
}
