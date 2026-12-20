package com.jitlogic.zorka.instrument.libs.fake;

import java.util.Date;

/**
 * Stands in for Quartz's {@code JobExecutionContext}, its {@code JobDetail} and key: the getters {@code QUARTZ_JOB_EXECUTE}
 * reads.
 */
public class FakeJob {

    private final String name;
    private final String group;

    public FakeJob(String name, String group) {
        this.name = name;
        this.group = group;
    }

    // JobExecutionContext

    public FakeJob getJobDetail() {
        return this;
    }

    public int getRefireCount() {
        return 2;
    }

    public Date getFireTime() {
        return new Date(1700000000000L);
    }

    public Date getScheduledFireTime() {
        return new Date(1700000000000L);
    }

    public Date getNextFireTime() {
        return new Date(1700000060000L);
    }

    public String getFireInstanceId() {
        return "inst-1";
    }

    public boolean isRecovering() {
        return false;
    }

    // JobDetail

    public Key getKey() {
        return new Key();
    }

    public String getDescription() {
        return "nightly";
    }

    public boolean isDurable() {
        return true;
    }

    public boolean isPersistJobDataAfterExecution() {
        return true;
    }

    public boolean isConcurrentExecutionDisabled() {
        return true;
    }

    public boolean isStateful() {
        return false;
    }

    public boolean isVolatile() {
        return false;
    }

    /** Stands in for Quartz's {@code JobKey}. */
    public class Key {
        public String getName() {
            return name;
        }

        public String getGroup() {
            return group;
        }
    }
}
