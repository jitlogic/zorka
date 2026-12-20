package io.grpc;

/** Fake of {@code io.grpc.MethodDescriptor}: only the full method name. */
public final class MethodDescriptor<ReqT, RespT> {

    private final String fullMethodName;

    private MethodDescriptor(String fullMethodName) {
        this.fullMethodName = fullMethodName;
    }

    /** Stand-in for the builder: {@code <package.Service>/<Method>}. */
    public static <ReqT, RespT> MethodDescriptor<ReqT, RespT> create(String fullMethodName) {
        return new MethodDescriptor<ReqT, RespT>(fullMethodName);
    }

    /** Not in grpc-java: a descriptor made with a null name throws here, for the fault tests. */
    public String getFullMethodName() {
        if (fullMethodName == null) {
            throw new IllegalStateException("hostile descriptor");
        }
        return fullMethodName;
    }
}
