package org.infinispan.client.hotrod.impl.operations;

import java.util.concurrent.CompletableFuture;

/** Fake of the base of the operations: itself the future; its {@code toString()} holds key and value. */
public abstract class AbstractHotRodOperation<T> extends CompletableFuture<T> implements HotRodOperation<T> {

    private final Object key;
    private final Object value;
    private final T answer;

    protected AbstractHotRodOperation(Object key, Object value, T answer) {
        this.key = key;
        this.value = value;
        this.answer = answer;
    }

    @Override
    public CompletableFuture<T> asCompletableFuture() {
        return this;
    }

    @Override
    public T answer() {
        return answer;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "{key=" + key + ", value=" + value + "}";
    }
}
