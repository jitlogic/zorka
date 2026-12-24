package org.springframework.batch.core.job;

import org.springframework.batch.core.FakeExecution;
import org.springframework.batch.core.JobInstance;

import java.util.List;

/** Fake of the job execution of Batch 6: its id is a {@code long}. */
public class JobExecution extends FakeExecution {

    private final long id;
    private final JobInstance jobInstance;

    public JobExecution(long id, JobInstance jobInstance) {
        this.id = id;
        this.jobInstance = jobInstance;
    }

    public long getId() {
        return id;
    }

    public JobInstance getJobInstance() {
        return jobInstance;
    }

    public List<Throwable> getAllFailureExceptions() {
        return failures;
    }
}
