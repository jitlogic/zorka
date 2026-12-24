package org.springframework.batch.core;

import java.util.List;

/** The state that the fakes of job and step executions of both Batch versions share. */
public abstract class FakeExecution {

    protected BatchStatus status = BatchStatus.STARTED;
    protected ExitStatus exitStatus = new ExitStatus("UNKNOWN");
    protected List<Throwable> failures;

    /** The state at the end of the run; an {@code exitCode} of null leaves the execution without an exit status. */
    public void end(BatchStatus status, String exitCode, List<Throwable> failures) {
        this.status = status;
        this.exitStatus = exitCode != null ? new ExitStatus(exitCode) : null;
        this.failures = failures;
    }

    public BatchStatus getStatus() {
        return status;
    }

    public ExitStatus getExitStatus() {
        return exitStatus;
    }
}
