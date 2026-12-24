package com.example.batchapp;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.FakeExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.job.AbstractJob;
import org.springframework.batch.core.step.AbstractStep;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Entry points of the fake application of the {@code spring/batch} tests, with JDK types only. */
public final class BatchScenarios {

    private BatchScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    /**
     * One run of a job, through the {@code execute} of Batch 5 or 6.
     *
     * @param body   what the job does before it ends with {@code status} and {@code failures}
     * @return the execution
     */
    public static Object job(int major, String name, String status, List<Throwable> failures, Runnable body) {
        JobInstance instance = name != null ? new JobInstance(name) : null;
        Job job = new Job(ending(status, failures, body));
        if (major == 5) {
            org.springframework.batch.core.JobExecution e = new org.springframework.batch.core.JobExecution(7, instance);
            job.execute(e);
            return e;
        }
        org.springframework.batch.core.job.JobExecution e =
            new org.springframework.batch.core.job.JobExecution(7, instance);
        job.execute(e);
        return e;
    }

    /** One run of a step, as {@link #job}; {@code counts}: read, write, filter, skip, commit, rollback. */
    public static Object step(int major, String jobName, String name, String status, List<Throwable> failures,
                              long[] counts, Runnable body) {
        JobInstance instance = new JobInstance(jobName);
        Step step = new Step(ending(status, failures, body));
        if (major == 5) {
            org.springframework.batch.core.StepExecution e = new org.springframework.batch.core.StepExecution(name,
                new org.springframework.batch.core.JobExecution(7, instance));
            e.count(counts);
            step.execute(e);
            return e;
        }
        org.springframework.batch.core.step.StepExecution e = new org.springframework.batch.core.step.StepExecution(
            name, new org.springframework.batch.core.job.JobExecution(7, instance));
        e.count(counts);
        step.execute(e);
        return e;
    }

    /** Runs a job and a step of each version with an execution whose getters throw. */
    public static void hostile(Runnable body) {
        Job job = new Job(e -> body.run());
        job.execute(new HostileJob5());
        job.execute(new HostileJob6());
        Step step = new Step(e -> body.run());
        step.execute(new HostileStep5());
        step.execute(new HostileStep6());
    }

    /** Runs a job and a step of each version with null for the execution. */
    public static void withoutExecution(Runnable body) {
        Job job = new Job(e -> body.run());
        job.execute((org.springframework.batch.core.JobExecution) null);
        job.execute((org.springframework.batch.core.job.JobExecution) null);
        Step step = new Step(e -> body.run());
        step.execute((org.springframework.batch.core.StepExecution) null);
        step.execute((org.springframework.batch.core.step.StepExecution) null);
    }

    private static final class HostileJob5 extends org.springframework.batch.core.JobExecution {
        HostileJob5() {
            super(7, null);
        }

        @Override
        public JobInstance getJobInstance() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public BatchStatus getStatus() {
            throw new IllegalStateException("hostile");
        }
    }

    private static final class HostileJob6 extends org.springframework.batch.core.job.JobExecution {
        HostileJob6() {
            super(7, null);
        }

        @Override
        public JobInstance getJobInstance() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public BatchStatus getStatus() {
            throw new IllegalStateException("hostile");
        }
    }

    private static final class HostileStep5 extends org.springframework.batch.core.StepExecution {
        HostileStep5() {
            super(null, null);
        }

        @Override
        public String getStepName() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public BatchStatus getStatus() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public long getReadCount() {
            throw new IllegalStateException("hostile");
        }
    }

    private static final class HostileStep6 extends org.springframework.batch.core.step.StepExecution {
        HostileStep6() {
            super(null, null);
        }

        @Override
        public String getStepName() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public BatchStatus getStatus() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public long getReadCount() {
            throw new IllegalStateException("hostile");
        }
    }

    private static Consumer<Object> ending(String status, List<Throwable> failures, Runnable body) {
        return execution -> {
            body.run();
            ((FakeExecution) execution).end(BatchStatus.valueOf(status), status, failures);
        };
    }

    private static final class Job extends AbstractJob {
        Job(Consumer<Object> body) {
            super(body);
        }
    }

    private static final class Step extends AbstractStep {
        Step(Consumer<Object> body) {
            super(body);
        }
    }
}
