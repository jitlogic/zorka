package org.springframework.cloud.task.listener;

import java.util.function.Consumer;

/** Fake of the class with which Spring Cloud Task starts and ends an execution: same fields and same order of steps. */
public class TaskLifecycleListener {

    /** What the repository and the listeners do at {@code create}, {@code startup} and {@code complete}; may throw. */
    private final Consumer<String> steps;
    /** What the repository returns at the start. */
    private final Object created;

    private Object taskExecution;
    private boolean started = false;
    private boolean finished = false;
    private boolean listenerFailed = false;
    private Throwable listenerException;
    private Throwable applicationFailedException;

    public TaskLifecycleListener(Object created, Consumer<String> steps) {
        this.created = created;
        this.steps = steps;
    }

    public void start() {
        doTaskStart();
        this.started = true;
    }

    private void doTaskStart() {
        try {
            steps.accept("create");
            this.taskExecution = created;
            try {
                steps.accept("startup");
            } catch (RuntimeException e) {
                this.listenerFailed = true;
                this.listenerException = e;
                throw e;
            }
        } catch (RuntimeException e) {
            this.applicationFailedException = e;
            this.doTaskEnd();
            throw e;
        }
    }

    /** The application is ready ({@code failure} null) or has failed. */
    public void onApplicationEvent(Throwable failure) {
        if (failure != null) {
            this.applicationFailedException = failure;
        }
        doTaskEnd();
    }

    public void stop() {
        this.doTaskEnd();
    }

    private void doTaskEnd() {
        if ((this.listenerFailed || this.started) && !this.finished) {
            steps.accept("complete");
            this.finished = true;
            steps.accept("close");
        }
    }
}
