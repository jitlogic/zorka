package org.springframework.batch.core;

/** Fake of Spring Batch's job instance (Batch 6 has it in {@code core.job}). */
public class JobInstance {

    private final String jobName;

    public JobInstance(String jobName) {
        this.jobName = jobName;
    }

    public String getJobName() {
        return jobName;
    }
}
