package io.grpc.internal;

import io.grpc.Status;

/** Fake of {@code io.grpc.internal.ServerStreamListener}. */
public interface ServerStreamListener extends StreamListener {

    void halfClosed();

    void closed(Status status);
}
