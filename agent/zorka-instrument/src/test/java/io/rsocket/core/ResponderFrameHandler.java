package io.rsocket.core;

import io.netty.buffer.ByteBuf;

/** Fake of rsocket-core's {@code ResponderFrameHandler}: frames a responder stream gets after the first one. */
interface ResponderFrameHandler {
    void handleCancel();

    void handleNext(ByteBuf followingFrame, boolean hasFollows, boolean isLastPayload);
}
