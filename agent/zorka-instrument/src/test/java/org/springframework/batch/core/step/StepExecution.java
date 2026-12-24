package org.springframework.batch.core.step;

import org.springframework.batch.core.FakeExecution;
import org.springframework.batch.core.job.JobExecution;

import java.util.List;

/** Fake of the step execution of Batch 6. */
public class StepExecution extends FakeExecution {

    private final String stepName;
    private final JobExecution jobExecution;
    private long[] counts = new long[6];

    public StepExecution(String stepName, JobExecution jobExecution) {
        this.stepName = stepName;
        this.jobExecution = jobExecution;
    }

    /** @param counts read, write, filter, skip, commit, rollback */
    public void count(long... counts) {
        this.counts = counts;
    }

    public String getStepName() {
        return stepName;
    }

    public JobExecution getJobExecution() {
        return jobExecution;
    }

    public long getReadCount() {
        return counts[0];
    }

    public long getWriteCount() {
        return counts[1];
    }

    public long getFilterCount() {
        return counts[2];
    }

    public long getSkipCount() {
        return counts[3];
    }

    public long getCommitCount() {
        return counts[4];
    }

    public long getRollbackCount() {
        return counts[5];
    }

    public List<Throwable> getFailureExceptions() {
        return failures;
    }
}
