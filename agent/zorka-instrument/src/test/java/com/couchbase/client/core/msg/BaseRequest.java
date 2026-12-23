package com.couchbase.client.core.msg;

import com.couchbase.client.core.error.CouchbaseException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/** Fake base of all requests: the first of {@code succeed}, {@code fail} and {@code cancel} completes it. */
public abstract class BaseRequest<R extends Response> implements Request<R> {

    private final CompletableFuture<R> response = new CompletableFuture<R>();
    private final AtomicBoolean completed = new AtomicBoolean();
    private final RequestContext context = new RequestContext();

    @Override
    public CompletableFuture<R> response() {
        return response;
    }

    @Override
    public void succeed(R result) {
        if (completed.compareAndSet(false, true)) {
            response.complete(result);
        }
    }

    @Override
    public void fail(Throwable error) {
        if (completed.compareAndSet(false, true)) {
            response.completeExceptionally(error);
        }
    }

    @Override
    public void cancel(CancellationReason reason, Function<Throwable, Throwable> exceptionTranslator) {
        if (completed.compareAndSet(false, true)) {
            response.completeExceptionally(exceptionTranslator.apply(
                new CouchbaseException("cancelled: " + reason.identifier())));
        }
    }

    @Override
    public RequestContext context() {
        return context;
    }
}
