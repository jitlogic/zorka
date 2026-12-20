package io.grpc.internal;

import io.grpc.Context;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.Status;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake of {@code io.grpc.internal.ServerCallImpl}: the call the transport creates; keeps what the application sent and
 * the status it closed with in place of a stream.
 */
public final class ServerCallImpl<ReqT, RespT> extends ServerCall<ReqT, RespT> {

    private final MethodDescriptor<ReqT, RespT> method;
    private final Context.CancellableContext context;
    private volatile boolean cancelled;
    private final List<Object> sent = new ArrayList<Object>();
    private volatile Status closedWith;

    public ServerCallImpl(MethodDescriptor<ReqT, RespT> method, Context context) {
        this.method = method;
        this.context = new Context.CancellableContext(context);
    }

    @Override
    public void request(int numMessages) {
    }

    @Override
    public void sendMessage(RespT message) {
        sent.add(message);
    }

    @Override
    public void close(Status status, Metadata trailers) {
        closedWith = status;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public MethodDescriptor<ReqT, RespT> getMethodDescriptor() {
        return method;
    }

    /** As grpc-java's package-private factory; public here so that the test transport can call it. */
    public ServerStreamListener newServerStreamListener(ServerCall.Listener<ReqT> listener) {
        return new ServerStreamListenerImpl<ReqT>(this, listener, context);
    }

    /** Not in grpc-java: what {@code close} got, null before. */
    public Status closedWith() {
        return closedWith;
    }

    /** Not in grpc-java: the messages sent. */
    public List<Object> sent() {
        return sent;
    }

    /** What the cancellation listener of the call's context does in grpc-java, before {@code closed} runs. */
    public void cancelledByTransport() {
        cancelled = true;
    }

    /** Fake of {@code io.grpc.internal.ServerCallImpl.ServerStreamListenerImpl}. */
    static final class ServerStreamListenerImpl<ReqT> implements ServerStreamListener {
        private final ServerCallImpl<ReqT, ?> call;
        private final ServerCall.Listener<ReqT> listener;
        private final Context.CancellableContext context;

        ServerStreamListenerImpl(ServerCallImpl<ReqT, ?> call, ServerCall.Listener<ReqT> listener,
                                 Context.CancellableContext context) {
            this.call = call;
            this.listener = listener;
            this.context = context;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void messagesAvailable(MessageProducer producer) {
            Object m;
            while ((m = producer.next()) != null) {
                listener.onMessage((ReqT) m);
            }
        }

        @Override
        public void halfClosed() {
            listener.onHalfClose();
        }

        @Override
        public void closed(Status status) {
            if (status.isOk()) {
                listener.onComplete();
            } else {
                call.cancelled = true;
                listener.onCancel();
            }
        }

        @Override
        public void onReady() {
            listener.onReady();
        }
    }
}
