package io.grpc.internal;

import io.grpc.ClientCall;
import io.grpc.Metadata;
import io.grpc.Status;

import java.util.concurrent.Executor;

/**
 * Fake of {@code io.grpc.internal.DelayedClientCall}: {@code start} wraps the listener in a {@link DelayedListener};
 * when the real call is set, it is started on the call executor (another thread) with the same headers.
 */
public class DelayedClientCall<ReqT, RespT> extends ClientCall<ReqT, RespT> {

    private final Executor callExecutor;
    private ClientCall<ReqT, RespT> realCall;
    private DelayedListener<RespT> delayedListener;
    private Metadata startHeaders;

    protected DelayedClientCall(Executor callExecutor) {
        this.callExecutor = callExecutor;
    }

    @Override
    public final void start(Listener<RespT> listener, Metadata headers) {
        boolean passThrough;
        synchronized (this) {
            delayedListener = new DelayedListener<RespT>(listener);
            startHeaders = headers;
            passThrough = realCall != null;
        }
        if (passThrough) {
            realCall.start(delayedListener, headers);
        }
    }

    /** Sets the real call; a call started before is started on the call executor. */
    public final void setCall(final ClientCall<ReqT, RespT> call) {
        final DelayedListener<RespT> l;
        final Metadata h;
        synchronized (this) {
            realCall = call;
            l = delayedListener;
            h = startHeaders;
        }
        if (l != null) {
            callExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    call.start(l, h);
                }
            });
        }
    }

    @Override
    public void request(int numMessages) {
    }

    @Override
    public void cancel(String message, Throwable cause) {
    }

    @Override
    public void halfClose() {
    }

    @Override
    public void sendMessage(ReqT message) {
    }

    /** Fake of {@code io.grpc.internal.DelayedClientCall.DelayedListener}. */
    static final class DelayedListener<RespT> extends Listener<RespT> {
        private final Listener<RespT> realListener;

        DelayedListener(Listener<RespT> listener) {
            this.realListener = listener;
        }

        @Override
        public void onClose(Status status, Metadata trailers) {
            realListener.onClose(status, trailers);
        }

        @Override
        public void onMessage(RespT message) {
            realListener.onMessage(message);
        }
    }
}
