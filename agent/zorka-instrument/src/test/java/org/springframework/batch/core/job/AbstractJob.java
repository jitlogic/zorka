package org.springframework.batch.core.job;

import java.util.function.Consumer;

/**
 * Fake of Spring Batch's class with the {@code execute} of Batch 5 and that of Batch 6. As the real ones, they end the
 * execution and return whatever its status; only what the body throws here gets out.
 */
public abstract class AbstractJob {

    private final Consumer<Object> body;

    protected AbstractJob(Consumer<Object> body) {
        this.body = body;
    }

    public final void execute(org.springframework.batch.core.JobExecution execution) {
        body.accept(execution);
    }

    public final void execute(JobExecution execution) {
        body.accept(execution);
    }
}
