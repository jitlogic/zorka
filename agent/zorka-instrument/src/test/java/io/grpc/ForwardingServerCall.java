package io.grpc;

/** Fake of {@code io.grpc.ForwardingServerCall} (grpc-java puts the forwarding into PartialForwardingServerCall). */
public abstract class ForwardingServerCall<ReqT, RespT> extends ServerCall<ReqT, RespT> {

    protected abstract ServerCall<ReqT, RespT> delegate();

    @Override
    public void request(int numMessages) {
        delegate().request(numMessages);
    }

    @Override
    public void sendMessage(RespT message) {
        delegate().sendMessage(message);
    }

    @Override
    public void close(Status status, Metadata trailers) {
        delegate().close(status, trailers);
    }

    @Override
    public boolean isCancelled() {
        return delegate().isCancelled();
    }

    @Override
    public MethodDescriptor<ReqT, RespT> getMethodDescriptor() {
        return delegate().getMethodDescriptor();
    }

    /** Fake of {@code io.grpc.ForwardingServerCall.SimpleForwardingServerCall}. */
    public abstract static class SimpleForwardingServerCall<ReqT, RespT> extends ForwardingServerCall<ReqT, RespT> {
        private final ServerCall<ReqT, RespT> delegate;

        protected SimpleForwardingServerCall(ServerCall<ReqT, RespT> delegate) {
            this.delegate = delegate;
        }

        @Override
        protected ServerCall<ReqT, RespT> delegate() {
            return delegate;
        }
    }
}
