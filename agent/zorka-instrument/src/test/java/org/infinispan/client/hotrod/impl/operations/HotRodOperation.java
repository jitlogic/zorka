package org.infinispan.client.hotrod.impl.operations;

import org.infinispan.client.hotrod.impl.Server;

import java.net.SocketTimeoutException;
import java.util.concurrent.CompletableFuture;

/**
 * Fake of the operation of Hot Rod 14.0 to 15.0: itself the future of its result, one constructor calling the other,
 * and a {@code toString()} that holds key and value.
 */
public abstract class HotRodOperation<T> extends CompletableFuture<T> {

    private final Object key;
    private final Object value;
    private final T answer;

    protected HotRodOperation(Object key, Object value, T answer) {
        this(key, value, answer, 0);
    }

    protected HotRodOperation(Object key, Object value, T answer, int flags) {
        this.key = key;
        this.value = value;
        this.answer = answer;
    }

    /** Sends the request; a retry calls it again. */
    public CompletableFuture<T> execute() {
        Server.receive(failure -> {
            if (Server.timeout) {
                completeExceptionally(new SocketTimeoutException(this + " timed out after 60000 ms"));
            } else if (failure != null) {
                completeExceptionally(failure);
            } else {
                complete(answer);
            }
        });
        return this;
    }

    @Override
    public boolean complete(T result) {
        return super.complete(result);
    }

    @Override
    public boolean completeExceptionally(Throwable error) {
        return super.completeExceptionally(error);
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "{key=" + key + ", value=" + value + "}";
    }
}
