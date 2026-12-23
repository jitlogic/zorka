package com.example.asyncapp;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** The fake application's bean with {@code @Async} methods. */
public class Worker {

    /** Runs the body on the executor's thread; the Future has its result. */
    public Future<Object> work(Callable<?> body) throws Exception {
        return CompletableFuture.completedFuture(body.call());
    }

    /** As {@link #work}, but an exception goes to the uncaught-exception handler. */
    public void fire(Callable<?> body) throws Exception {
        body.call();
    }
}
