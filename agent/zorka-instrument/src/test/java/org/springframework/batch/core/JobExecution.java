package org.springframework.batch.core;

import java.util.List;

/** Fake of the job execution of Batch 5: its id is a {@code Long}. */
public class JobExecution extends FakeExecution {

    private final long id;
    private final JobInstance jobInstance;

    public JobExecution(long id, JobInstance jobInstance) {
        this.id = id;
        this.jobInstance = jobInstance;
    }

    public Long getId() {
        return id;
    }

    public JobInstance getJobInstance() {
        return jobInstance;
    }

    public List<Throwable> getAllFailureExceptions() {
        return failures;
    }
}
