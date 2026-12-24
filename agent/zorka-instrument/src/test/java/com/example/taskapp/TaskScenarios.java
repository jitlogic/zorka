package com.example.taskapp;

import org.springframework.cloud.task.listener.TaskLifecycleListener;
import org.springframework.cloud.task.repository.TaskExecution;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Entry points of the fake application of the {@code spring/task} tests, with JDK types only. */
public final class TaskScenarios {

    private TaskScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    /** @param steps called at {@code create}, {@code startup}, {@code complete} and {@code close}; may throw */
    public static Object task(Object executionId, Object exitCode, Object taskName, Object startTime, Object endTime,
                              Consumer<String> steps) {
        return new TaskLifecycleListener(new TaskExecution(executionId, exitCode, taskName, startTime, endTime), steps);
    }

    /** A task whose execution is this object, or that has none. */
    public static Object taskOf(Object execution, Consumer<String> steps) {
        return new TaskLifecycleListener(execution, steps);
    }

    public static void start(Object task) {
        ((TaskLifecycleListener) task).start();
    }

    public static void ready(Object task) {
        ((TaskLifecycleListener) task).onApplicationEvent(null);
    }

    public static void failed(Object task, Throwable failure) {
        ((TaskLifecycleListener) task).onApplicationEvent(failure);
    }

    public static void stop(Object task) {
        ((TaskLifecycleListener) task).stop();
    }
}
