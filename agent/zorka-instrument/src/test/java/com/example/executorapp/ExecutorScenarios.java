package com.example.executorapp;

import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ExecutorConfigurationSupport;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;

/** Entry points of the fake application for the tests, with JDK types only. */
public final class ExecutorScenarios {

    private ExecutorScenarios() {
    }

    /** An initialized {@code ThreadPoolTaskExecutor}; null names are not set. */
    public static Object pool(String beanName, String prefix, int size, int queueCapacity) {
        ThreadPoolTaskExecutor e = new ThreadPoolTaskExecutor();
        e.setPoolSize(size);
        e.setQueueCapacity(queueCapacity);
        return initialize(e, beanName, prefix);
    }

    /** An initialized {@code ThreadPoolTaskScheduler} with one thread. */
    public static Object scheduler(String beanName) {
        return initialize(new ThreadPoolTaskScheduler(), beanName, null);
    }

    /** An initialized factory bean whose {@code executor} is the given one, which may be null. */
    public static Object holder(String beanName, final ExecutorService executor) {
        return initialize(new ExecutorConfigurationSupport() {
            @Override
            protected ExecutorService initializeExecutor(ThreadFactory threadFactory) {
                return executor;
            }
        }, beanName, null);
    }

    private static Object initialize(ExecutorConfigurationSupport e, String beanName, String prefix) {
        if (beanName != null) {
            e.setBeanName(beanName);
        }
        if (prefix != null) {
            e.setThreadNamePrefix(prefix);
        }
        e.initialize();
        return e;
    }

    /** Initializes it once more. */
    public static void initializeAgain(Object executor) {
        ((ExecutorConfigurationSupport) executor).initialize();
    }

    public static Object simple(String prefix) {
        return new SimpleAsyncTaskExecutor(prefix);
    }

    public static void execute(Object executor, Runnable task) {
        if (executor instanceof ThreadPoolTaskExecutor) {
            ((ThreadPoolTaskExecutor) executor).execute(task);
        } else {
            ((SimpleAsyncTaskExecutor) executor).execute(task);
        }
    }

    public static Object submit(Object executor, Callable<?> task) {
        return executor instanceof ThreadPoolTaskExecutor ? ((ThreadPoolTaskExecutor) executor).submit(task)
            : ((SimpleAsyncTaskExecutor) executor).submit(task);
    }

    /** Schedules a task that first runs in an hour. */
    public static Object schedule(Object scheduler, Runnable task) {
        return ((ThreadPoolTaskScheduler) scheduler).scheduleWithFixedDelay(task, Duration.ofHours(1));
    }

    public static void shutdown(Object executor) {
        if (executor instanceof SimpleAsyncTaskExecutor) {
            ((SimpleAsyncTaskExecutor) executor).close();
        } else {
            ((ExecutorConfigurationSupport) executor).shutdown();
        }
    }

    public static Throwable rejection() {
        return new TaskRejectedException("test");
    }

    /** @return the last {@code TaskRejectedException} made */
    public static Throwable lastRejection() {
        return TaskRejectedException.last;
    }
}
