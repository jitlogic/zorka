package io.grpc;

/** Fake of {@code io.grpc.ServerCallHandler}. */
public interface ServerCallHandler<RequestT, ResponseT> {
    ServerCall.Listener<RequestT> startCall(ServerCall<RequestT, ResponseT> call, Metadata headers);
}
