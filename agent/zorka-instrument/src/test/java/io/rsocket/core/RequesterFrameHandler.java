package io.rsocket.core;

import io.rsocket.Payload;

/** Fake of rsocket-core's {@code RequesterFrameHandler}: frames a requester stream gets. */
interface RequesterFrameHandler {
    void handlePayload(Payload value);

    void handleComplete();

    void handleError(Throwable cause);

    void handlePermitError(Throwable cause);

    void cancel();
}
