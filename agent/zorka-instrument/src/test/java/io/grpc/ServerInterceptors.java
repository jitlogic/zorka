package io.grpc;

/** Fake of {@code io.grpc.ServerInterceptors}: wraps a handler in interceptors, the last one outermost. */
public final class ServerInterceptors {

    private ServerInterceptors() {
    }

    public static <ReqT, RespT> ServerCallHandler<ReqT, RespT> interceptHandler(ServerCallHandler<ReqT, RespT> handler,
                                                                               ServerInterceptor... interceptors) {
        ServerCallHandler<ReqT, RespT> h = handler;
        for (ServerInterceptor i : interceptors) {
            h = new InterceptCallHandler<ReqT, RespT>(i, h);
        }
        return h;
    }

    static final class InterceptCallHandler<ReqT, RespT> implements ServerCallHandler<ReqT, RespT> {
        private final ServerInterceptor interceptor;
        private final ServerCallHandler<ReqT, RespT> callHandler;

        InterceptCallHandler(ServerInterceptor interceptor, ServerCallHandler<ReqT, RespT> callHandler) {
            this.interceptor = interceptor;
            this.callHandler = callHandler;
        }

        @Override
        public ServerCall.Listener<ReqT> startCall(ServerCall<ReqT, RespT> call, Metadata headers) {
            return interceptor.interceptCall(call, headers, callHandler);
        }
    }
}
