package com.jitlogic.zorka.instrument.libs.fake;

import java.util.Date;

/**
 * Stands in for Quartz's {@code JobExecutionContext}, its {@code JobDetail} and key: the getters {@code QUARTZ_JOB_EXECUTE}
 * reads that every version has. {@link V1}, {@link V23} and {@link V25} add those of one version.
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

    /** Stands in for Quartz's {@code JobKey}. */
    public class Key {
        public String getName() {
            return name;
        }

        public String getGroup() {
            return group;
        }
    }

    /** Quartz 1.x. */
    public static class V1 extends FakeJob {
        public V1(String name, String group) {
            super(name, group);
        }

        public boolean isStateful() {
            return false;
        }

        public boolean isVolatile() {
            return false;
        }
    }

    /** Quartz 2.3, with its own spelling. */
    public static class V23 extends FakeJob {
        public V23(String name, String group) {
            super(name, group);
        }

        public boolean isConcurrentExectionDisallowed() {
            return true;
        }
    }

    /** Quartz 2.5. */
    public static class V25 extends FakeJob {
        public V25(String name, String group) {
            super(name, group);
        }

        public boolean isConcurrentExecutionDisallowed() {
            return true;
        }
    }
}
