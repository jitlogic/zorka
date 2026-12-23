package org.springframework.core.task;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

/** Fake: no pool, every entry point delegates to {@code execute(Runnable, long)}, which rejects once closed. */
public class SimpleAsyncTaskExecutor {

    private final String threadNamePrefix;
    private volatile boolean closed;

    public SimpleAsyncTaskExecutor(String threadNamePrefix) {
        this.threadNamePrefix = threadNamePrefix;
    }

    public String getThreadNamePrefix() {
        return threadNamePrefix;
    }

    public void close() {
        closed = true;
    }

    public void execute(Runnable task) {
        execute(task, Long.MAX_VALUE);
    }

    public void execute(Runnable task, long startTimeout) {
        if (closed) {
            throw new TaskRejectedException("has been closed already");
        }
        new Thread(task, threadNamePrefix + "1").start();
    }

    public <T> Future<T> submit(Callable<T> task) {
        FutureTask<T> future = new FutureTask<T>(task);
        execute(future, Long.MAX_VALUE);
        return future;
    }
}
