package org.quartz;

/** Quartz fake: the hook of {@code QUARTZ_JOB_EXECUTE}. */
public interface Job {

    void execute(JobExecutionContext context) throws JobExecutionException;
}
