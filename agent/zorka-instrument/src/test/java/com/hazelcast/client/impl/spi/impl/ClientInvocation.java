package com.hazelcast.client.impl.spi.impl;

import com.hazelcast.spi.impl.InternalCompletableFuture;

/** Fake of one client request: sent by {@code invoke}, completed by the response or a failure. */
public class ClientInvocation {

    private final Object objectName;
    final Object answer;
    final InternalCompletableFuture<Object> future = new InternalCompletableFuture<Object>();

    public ClientInvocation(Object objectName, Object answer) {
        this.objectName = objectName;
        this.answer = answer;
    }

    public InternalCompletableFuture<Object> invoke() {
        Cluster.send(this);
        return future;
    }

    public InternalCompletableFuture<Object> invokeUrgent() {
        Cluster.send(this);
        return future;
    }

    protected void complete(Object value) {
        future.complete(value);
    }

    protected void completeExceptionally(Throwable error) {
        future.completeExceptionally(error);
    }

    @Override
    public String toString() {
        return "ClientInvocation{" + objectName + " " + answer + "}";
    }
}
