package reactor.netty.channel;

/** Test helper (no Reactor Netty class): calls the protected members of {@link ChannelOperations} as Reactor Netty does. */
public final class TestCalls {

    private TestCalls() {
    }

    public static void outboundComplete(ChannelOperations ops) {
        ops.onOutboundComplete();
    }

    public static void outboundError(ChannelOperations ops, Throwable t) {
        ops.onOutboundError(t);
    }

    public static void inboundClose(ChannelOperations ops) {
        ops.onInboundClose();
    }

    public static void terminate(ChannelOperations ops) {
        ops.terminate();
    }
}
