package com.example.quartzapp;

import org.quartz.InterruptableJob;
import org.quartz.Job;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Trigger;
import org.quartz.spi.SchedulerSignaler;

import java.util.Date;
import java.util.concurrent.Callable;

/** What a Quartz scheduler does with the application's jobs, over the fakes of {@code org.quartz}. */
public final class QuartzScenarios {

    private QuartzScenarios() {
    }

    /**
     * One run of a job.
     *
     * @param kind {@code plain}, {@code interruptable} (declares only {@link InterruptableJob}) or {@code overriding}
     *             (its {@code execute} calls {@code super.execute})
     * @param body what the job does
     */
    public static void execute(String kind, String name, Date fire, Date scheduled, Callable<?> body)
        throws JobExecutionException {
        job(kind, body).execute(new Context(name, fire, scheduled));
    }

    /** What a job throws. */
    public static Throwable failure() {
        return new JobExecutionException("app");
    }

    /**
     * A misfire of a trigger.
     *
     * @param job      name of the trigger's job; null for a trigger without a job key
     * @param listener what the scheduler's listeners do
     */
    public static void misfire(String job, Runnable listener) {
        new Signaler(listener).notifyTriggerListenersMisfired(() -> job != null ? new JobKey(job, "DEFAULT") : null);
    }

    private static Job job(String kind, Callable<?> body) {
        switch (kind) {
            case "plain":
                return new PlainJob(body);
            case "interruptable":
                return new StoppableJob(body);
            case "overriding":
                return new OverridingJob(body);
            default:
                throw new IllegalArgumentException(kind);
        }
    }

    private static void run(Callable<?> body) throws JobExecutionException {
        try {
            body.call();
        } catch (JobExecutionException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static class PlainJob implements Job {

        private final Callable<?> body;

        PlainJob(Callable<?> body) {
            this.body = body;
        }

        @Override
        public void execute(JobExecutionContext context) throws JobExecutionException {
            run(body);
        }
    }

    static class OverridingJob extends PlainJob {

        OverridingJob(Callable<?> body) {
            super(body);
        }

        @Override
        public void execute(JobExecutionContext context) throws JobExecutionException {
            super.execute(context);
        }
    }

    static class StoppableJob implements InterruptableJob {

        private final Callable<?> body;

        StoppableJob(Callable<?> body) {
            this.body = body;
        }

        @Override
        public void execute(JobExecutionContext context) throws JobExecutionException {
            run(body);
        }

        @Override
        public void interrupt() {
            // nothing to stop
        }
    }

    static class Signaler implements SchedulerSignaler {

        private final Runnable listener;

        Signaler(Runnable listener) {
            this.listener = listener;
        }

        @Override
        public void notifyTriggerListenersMisfired(Trigger trigger) {
            listener.run();
        }
    }

    /** The context of a run and the detail of its job. */
    static class Context implements JobExecutionContext, JobDetail {

        private final String name;
        private final Date fire;
        private final Date scheduled;

        Context(String name, Date fire, Date scheduled) {
            this.name = name;
            this.fire = fire;
            this.scheduled = scheduled;
        }

        @Override
        public JobDetail getJobDetail() {
            return this;
        }

        @Override
        public int getRefireCount() {
            return 2;
        }

        @Override
        public Date getFireTime() {
            return fire;
        }

        @Override
        public Date getScheduledFireTime() {
            return scheduled;
        }

        @Override
        public Date getNextFireTime() {
            return null;
        }

        @Override
        public String getFireInstanceId() {
            return "inst-1";
        }

        @Override
        public boolean isRecovering() {
            return false;
        }

        @Override
        public JobKey getKey() {
            return new JobKey(name, "DEFAULT");
        }

        @Override
        public String getDescription() {
            return null;
        }

        @Override
        public boolean isDurable() {
            return true;
        }

        @Override
        public boolean isPersistJobDataAfterExecution() {
            return false;
        }

        @Override
        public boolean isConcurrentExecutionDisallowed() {
            return true;
        }
    }
}
