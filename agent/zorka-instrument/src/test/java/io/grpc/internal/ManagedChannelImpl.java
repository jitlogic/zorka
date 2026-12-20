package io.grpc.internal;

import io.grpc.MethodDescriptor;

import java.util.concurrent.Executor;

/** Fake of {@code io.grpc.internal.ManagedChannelImpl}: only the pending call of its {@code RealChannel}. */
public final class ManagedChannelImpl {

    private ManagedChannelImpl() {
    }

    /** Fake of {@code io.grpc.internal.ManagedChannelImpl.RealChannel}. */
    public static final class RealChannel {

        private RealChannel() {
        }

        /** Fake of {@code ManagedChannelImpl.RealChannel.PendingCall}: a delayed call that knows its method. */
        public static final class PendingCall<ReqT, RespT> extends DelayedClientCall<ReqT, RespT> {
            final MethodDescriptor<ReqT, RespT> method;

            public PendingCall(MethodDescriptor<ReqT, RespT> method, Executor callExecutor) {
                super(callExecutor);
                this.method = method;
            }
        }
    }
}
