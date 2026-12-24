package org.quartz;

/** Quartz fake: the getter {@code QUARTZ_MISFIRE} reads. */
public interface Trigger {

    JobKey getJobKey();
}
