package io.grpc.internal;

import io.grpc.ClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Status;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake of {@code io.grpc.internal.ClientCallImpl}: keeps the listener and the headers it was started with; the test
 * transport ends the call with {@link #closeFromTransport}.
 */
public final class ClientCallImpl<ReqT, RespT> extends ClientCall<ReqT, RespT> {

    private final MethodDescriptor<ReqT, RespT> method;
    private final RuntimeException startFailure;
    private volatile Listener<RespT> observer;
    private volatile Metadata headers;
    private final List<Object> sent = new ArrayList<Object>();

    public ClientCallImpl(MethodDescriptor<ReqT, RespT> method) {
        this(method, null);
    }

    /** Not in grpc-java: a call whose {@code start} throws {@code startFailure}. */
    public ClientCallImpl(MethodDescriptor<ReqT, RespT> method, RuntimeException startFailure) {
        this.method = method;
        this.startFailure = startFailure;
    }

    @Override
    public void start(Listener<RespT> observer, Metadata headers) {
        if (startFailure != null) {
            throw startFailure;
        }
        this.observer = observer;
        this.headers = headers;
    }

    @Override
    public void request(int numMessages) {
    }

    @Override
    public void cancel(String message, Throwable cause) {
        closeFromTransport(Status.CANCELLED.withDescription(message));
    }

    @Override
    public void halfClose() {
    }

    @Override
    public void sendMessage(ReqT message) {
        sent.add(message);
    }

    /** What grpc-java's {@code closeObserver} does when the stream ends. */
    public void closeFromTransport(Status status) {
        observer.onClose(status, new Metadata());
    }

    /** Not in grpc-java: the headers {@code start} got, null before. */
    public Metadata startedWith() {
        return headers;
    }

    /** Not in grpc-java: true once started. */
    public boolean started() {
        return observer != null;
    }
}
