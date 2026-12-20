package com.example.grpcapp;

import io.grpc.ClientCall;
import io.grpc.Metadata;
import io.grpc.Status;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The stub's listener (grpc-java: {@code ClientCalls.UnaryStreamToFuture}): the key of the client Async Span. */
public class ResponseListener extends ClientCall.Listener<String> {

    private final CountDownLatch closed = new CountDownLatch(1);
    private volatile Status status;

    @Override
    public void onClose(Status status, Metadata trailers) {
        this.status = status;
        closed.countDown();
    }

    public Status await() throws InterruptedException {
        if (!closed.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("not closed");
        }
        return status;
    }
}
