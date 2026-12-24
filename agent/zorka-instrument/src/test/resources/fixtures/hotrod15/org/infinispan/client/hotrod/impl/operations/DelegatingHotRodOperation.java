package org.infinispan.client.hotrod.impl.operations;

import java.util.concurrent.CompletableFuture;

/** Fake of a wrapper of an operation (data format, flags): the future is the wrapped one's. */
public abstract class DelegatingHotRodOperation<T> implements HotRodOperation<T> {

    protected final HotRodOperation<T> delegate;

    protected DelegatingHotRodOperation(HotRodOperation<T> delegate) {
        this.delegate = delegate;
    }

    @Override
    public CompletableFuture<T> asCompletableFuture() {
        return delegate.asCompletableFuture();
    }

    @Override
    public T answer() {
        return delegate.answer();
    }

    @Override
    public String toString() {
        return delegate.toString();
    }
}
