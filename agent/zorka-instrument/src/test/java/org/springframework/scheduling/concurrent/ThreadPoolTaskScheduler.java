package org.springframework.scheduling.concurrent;

import org.springframework.core.task.TaskRejectedException;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/** Fake: a real JDK scheduled pool of one thread behind Spring's entry points. */
public class ThreadPoolTaskScheduler extends ExecutorConfigurationSupport {

    private ScheduledExecutorService scheduledExecutor;

    @Override
    protected ExecutorService initializeExecutor(ThreadFactory threadFactory) {
        scheduledExecutor = new ScheduledThreadPoolExecutor(1, threadFactory);
        return scheduledExecutor;
    }

    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Duration delay) {
        try {
            return scheduledExecutor.scheduleWithFixedDelay(task, delay.toMillis(), delay.toMillis(),
                TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ex) {
            throw new TaskRejectedException("did not accept task", ex);
        }
    }
}
