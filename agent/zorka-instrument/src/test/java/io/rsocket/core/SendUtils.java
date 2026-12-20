package io.rsocket.core;

import io.netty.buffer.ByteBufAllocator;
import io.rsocket.DuplexConnection;
import io.rsocket.Payload;
import io.rsocket.frame.FrameType;

/** Fake of rsocket-core's {@code SendUtils}: the first frame of a request goes out here, releasing its payload. */
final class SendUtils {

    private SendUtils() {
    }

    static void sendReleasingPayload(int streamId, FrameType type, int mtu, Payload payload,
                                     DuplexConnection connection, ByteBufAllocator allocator, boolean requester) {
        try {
            connection.sendPayload(streamId, type.name(), payload);
        } finally {
            payload.release();
        }
    }

    static void sendReleasingPayload(int streamId, FrameType type, long initialRequestN, int mtu, Payload payload,
                                     DuplexConnection connection, ByteBufAllocator allocator, boolean requester) {
        sendReleasingPayload(streamId, type, mtu, payload, connection, allocator, requester);
    }
}
