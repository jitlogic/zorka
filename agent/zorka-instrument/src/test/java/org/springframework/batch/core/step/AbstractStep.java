package org.springframework.batch.core.step;

import java.util.function.Consumer;

/**
 * Fake of Spring Batch's class with the {@code execute} of Batch 5 and that of Batch 6. As the real ones, they end the
 * execution and return whatever its status; only what the body throws here gets out.
 */
public abstract class AbstractStep {

    private final Consumer<Object> body;

    protected AbstractStep(Consumer<Object> body) {
        this.body = body;
    }

    public final void execute(org.springframework.batch.core.StepExecution execution) {
        body.accept(execution);
    }

    public final void execute(StepExecution execution) {
        body.accept(execution);
    }
}
