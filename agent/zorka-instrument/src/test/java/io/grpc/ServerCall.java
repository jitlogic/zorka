package io.grpc;

/** Fake of {@code io.grpc.ServerCall}. */
public abstract class ServerCall<ReqT, RespT> {

    /** Fake of {@code io.grpc.ServerCall.Listener}. */
    public abstract static class Listener<ReqT> {
        public void onMessage(ReqT message) {
        }

        public void onHalfClose() {
        }

        public void onCancel() {
        }

        public void onComplete() {
        }

        public void onReady() {
        }
    }

    public abstract void request(int numMessages);

    public void sendHeaders(Metadata headers) {
    }

    public abstract void sendMessage(RespT message);

    public abstract void close(Status status, Metadata trailers);

    public abstract boolean isCancelled();

    public abstract MethodDescriptor<ReqT, RespT> getMethodDescriptor();
}
