package com.couchbase.client.core.msg;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Fake request. */
public interface Request<R extends Response> {

    CompletableFuture<R> response();

    void succeed(R result);

    void fail(Throwable error);

    void cancel(CancellationReason reason, Function<Throwable, Throwable> exceptionTranslator);

    RequestContext context();

    default String bucket() {
        return null;
    }

    default String name() {
        return getClass().getSimpleName().replace("Request", "").toLowerCase();
    }
}
