package org.quartz;

/** Quartz 2.5 fake: the getters {@code QUARTZ_JOB_EXECUTE} reads. */
public interface JobDetail {

    JobKey getKey();

    String getDescription();

    boolean isDurable();

    boolean isPersistJobDataAfterExecution();

    boolean isConcurrentExecutionDisallowed();
}
