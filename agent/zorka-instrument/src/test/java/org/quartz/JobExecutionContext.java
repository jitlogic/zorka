package org.quartz;

import java.util.Date;

/** Quartz fake: the getters {@code QUARTZ_JOB_EXECUTE} reads. */
public interface JobExecutionContext {

    JobDetail getJobDetail();

    int getRefireCount();

    Date getFireTime();

    Date getScheduledFireTime();

    Date getNextFireTime();

    String getFireInstanceId();

    boolean isRecovering();
}
