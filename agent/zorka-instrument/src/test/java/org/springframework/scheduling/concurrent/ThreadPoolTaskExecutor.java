package org.springframework.scheduling.concurrent;

import org.springframework.core.task.TaskRejectedException;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Fake: a real JDK pool behind Spring's entry points, which translate the JDK's rejection. */
public class ThreadPoolTaskExecutor extends ExecutorConfigurationSupport {

    private int poolSize = 1;
    private int queueCapacity = Integer.MAX_VALUE;
    private ThreadPoolExecutor threadPoolExecutor;

    /** Core and maximum pool size. */
    public void setPoolSize(int size) {
        this.poolSize = size;
    }

    public void setQueueCapacity(int capacity) {
        this.queueCapacity = capacity;
    }

    @Override
    protected ExecutorService initializeExecutor(ThreadFactory threadFactory) {
        // an anonymous subclass, as from Spring 6.1
        threadPoolExecutor = new ThreadPoolExecutor(poolSize, poolSize, 60, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(queueCapacity), threadFactory) {
        };
        return threadPoolExecutor;
    }

    public void execute(Runnable task) {
        try {
            threadPoolExecutor.execute(task);
        } catch (RejectedExecutionException ex) {
            throw new TaskRejectedException("did not accept task", ex);
        }
    }

    public <T> Future<T> submit(Callable<T> task) {
        try {
            return threadPoolExecutor.submit(task);
        } catch (RejectedExecutionException ex) {
            throw new TaskRejectedException("did not accept task", ex);
        }
    }
}
