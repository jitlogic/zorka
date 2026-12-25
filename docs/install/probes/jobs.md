---
layout: docs
title: "Probe Group jobs"
short: "jobs"
comment: "scheduled and batch jobs: Spring @Scheduled, Quartz, Spring Batch, Spring Cloud Task"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 47
---

The Probe Group `jobs` shows the work an application starts by itself, without a request. Every run of a Spring
`@Scheduled` method or of a Quartz job is one Span of Trace Type `job` with the name of the job, and is counted with its
duration, its errors and the time of the last success, so that a job that fails, gets slow or stops running can be seen.
The run of a reactive `@Scheduled` method (one that returns a `Mono`, a `Flux` or another Publisher) lasts from the
subscription to the end of the Publisher, on whatever thread it ends. The Publisher is not wrapped, replaced or
subscribed to. Every run of a Spring Batch job is such a Span too, with a child Span per step that has the item counts of
the step (see Spring Batch below). The execution of a Spring Cloud Task application is one Span (see Spring Cloud Task
below).

For Quartz the group also shows how long after its planned time a job started, and counts the misfires of its triggers.

Four Modules register the group: `spring/scheduling` (Module Trigger `org.springframework.scheduling`), `spring/batch`
(Module Trigger `org.springframework.batch`), `spring/task` (Module Trigger `org.springframework.cloud.task`) and
`libs/quartz` (Module Trigger `org.quartz`). Each is created when the application loads classes of its library (or list it in `modules`).

## Key and default

- Key `jobs.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jobs.instrument = no` no Probe of the group is registered, runs of `@Scheduled` methods, Quartz jobs, Spring Batch jobs and Spring Cloud Tasks do not appear in traces, and their metrics are not exported. No data options.
- The Spans need `tracer = yes`, those of reactive methods and Spring Cloud Tasks also the local tracer (`tracer.type = local`). With `tracer = no` the metrics stay the same.
- Obsolete keys, prefix `quartz.`: `trace`, `trace.time`, `stats`, `stats.mbean`. They are ignored, each with one warning: use `jobs.instrument` for the group and `tracer.min.trace.time` for the shortest run that is traced.

## Libraries and Boot lines

- Library Spring Framework 6.0 to 7.1 (`spring-context`), managed on every Boot line from 3.0 to 4.2. The hooked classes have the same names and methods in every version, and no `javax` or `jakarta` type, so one set of Probes serves all of them.
- Reactive `@Scheduled` methods exist from Spring Framework 6.1 (Boot 3.2).
- Library Spring Batch 5.0.4 to 6.1.1 (`spring-batch-core`), managed on every Boot line from 3.0 to 4.2; see Spring Batch below.
- Library Spring Cloud Task 3.0.4 to 5.1.0 (`spring-cloud-task-core`), with every Boot line from 3.0 to 4.2; see Spring Cloud Task below.
- Library Quartz 2.3.2 (Boot 3.0 to 3.4) and 2.5.2 (Boot 3.5 to 4.2), with Spring's `QuartzJobBean` or without Spring. The hooked methods are the same in both.

## Probes

The Probes of `spring/scheduling` and `libs/quartz`; those of `spring/batch` and `spring/task` are under Spring Batch and Spring Cloud Task below.

- Probe `SCHEDULED_RUN`: hooks `org.springframework.scheduling.support.ScheduledMethodRunnable#run()`, one run of an `@Scheduled` method or of an XML `<task:scheduled>` entry; records the Span and the metrics.
- Probe `SCHEDULED_REACTIVE_NAME`: hooks `org.springframework.scheduling.annotation.ScheduledAnnotationReactiveSupport#createSubscriptionRunnable(Method, Object, Scheduled, Supplier, List)`, called once per reactive method when its bean is made; keeps the name of the job, which later calls do not know.
- Probe `SCHEDULED_REACTIVE_BEGIN`: hooks `ScheduledAnnotationReactiveSupport$SubscribingRunnable#subscribe(TrackingSubscriber, Observation)`, the subscription of one run; begins an Async Span.
- Probe `SCHEDULED_REACTIVE_END`: hooks `onComplete()`, `onError(Throwable)` and `run()` (the cancel at shutdown) of `ScheduledAnnotationReactiveSupport$TrackingSubscriber`; the first of them ends the Span and records the metrics. A cancelled run is in no metric.
- Probe `QUARTZ_JOB_EXECUTE`: hooks `execute(JobExecutionContext)` of every class that implements `org.quartz.Job`, itself, through a superclass or through another interface such as `InterruptableJob`; records the Span and the metrics. An `execute` that calls `super.execute` is one run.
- Probe `QUARTZ_MISFIRE`: hooks `org.quartz.spi.SchedulerSignaler#notifyTriggerListenersMisfired(Trigger)`, with which the job store tells the scheduler about a misfire; counts it, without a Span. No listener is registered with the scheduler.

## Trace Types and attributes

- Trace Type `job`; technology attribute `job.system`, which is `spring.scheduling`, `quartz`, `spring.batch` (see Spring Batch below) or `spring.cloud.task` (see Spring Cloud Task below); attribute `job.name`. Names are described in `install/common/names.md`.
- For an `@Scheduled` method `job.name` is `<class>.<method>`, for example `ReportJobs.nightly`: the simple name of the class of the bean, without the suffix of a CGLIB proxy. For a bean behind a JDK proxy it is the simple name of the interface that declares the method.
- For a Quartz job `job.name` is the name of the job key, and `job.schedule.delay` is the time in milliseconds from the planned to the actual start (absent when Quartz gives no planned time).
- Other attributes of a Quartz job: `job.group`, `job.description`, `job.instance.id`, `job.recovering`, `job.refire_count`, `job.fire_time`, `job.scheduled_time`, `job.next_fire_time`, `job.quartz.durable`, `job.quartz.persist_data`, `job.quartz.concurrency_disallowed` and, on Quartz 1.x only, `job.quartz.volatile` and `job.quartz.stateful`. What a run does not have, such as a description or a next fire time, is left out.
- A run is a Root Span, or a child when it is started inside another Span. A run that throws, or whose Publisher ends with an error, has the error mark.
- A run shorter than `tracer.min.trace.time` leaves no trace unless it failed; the metrics count every run.

## Metrics

- Metric `job.duration` (seconds, one per run): Prometheus `job_duration_seconds` with labels `job_system`, `job_name` and, for failed runs, `error_type` (the class of the exception). Zabbix keys `job.calls[{#SYSTEM},{#NAME}]`, `job.errors`, `job.time`, `job.max`, `job.avg1`, `job.avg5`, `job.avg15`, `job.threads` with the same arguments; discovery `job.discovery`, LLD macros `{#SYSTEM}`, `{#NAME}`. `job.threads` is not measured for this group and reads 0.
- Metric `job.last_success.time` (when the last run without an error ended, in seconds since 1970-01-01 UTC, a gauge): Prometheus `job_last_success_time_seconds` with labels `job_system` and `job_name`. Zabbix key `job.last_success.time.value[{#SYSTEM},{#NAME}]`; discovery `job.last_success.time.discovery`, LLD macros `{#SYSTEM}`, `{#NAME}`. A job has no series before its first success.
- Metric `job.schedule.delay` (Quartz; seconds from the planned to the actual start, one per run, counted when the run starts): Prometheus `job_schedule_delay_seconds` with labels `job_system` and `job_name`. Zabbix keys `job.schedule.delay.calls[{#SYSTEM},{#NAME}]`, `job.schedule.delay.errors`, `job.schedule.delay.time`, `job.schedule.delay.max`, `job.schedule.delay.avg1`, `job.schedule.delay.avg5`, `job.schedule.delay.avg15`, `job.schedule.delay.threads` with the same arguments; discovery `job.schedule.delay.discovery`, LLD macros `{#SYSTEM}`, `{#NAME}`. `job.schedule.delay.threads` is not measured for this group and reads 0. A failed run is no error of the delay. A run that makes up for a misfire is planned for the time the misfire was found, so its delay is small. A job that refires immediately (`JobExecutionException` with `refireImmediately`) runs again with the same times, so each refire records the delay of its first start again.
- Metric `job.misfires` (Quartz; misfires of a job's triggers, a counter): Prometheus `job_misfires_total` with labels `job_system` and `job_name`. Zabbix key `job.misfires.count[{#SYSTEM},{#NAME}]`; discovery `job.misfires.discovery`, LLD macros `{#SYSTEM}`, `{#NAME}`. One misfire can stand for several planned runs, because Quartz reports a misfired trigger once.
- An alert for a job that stopped succeeding compares the gauge with the clock, for example in Prometheus `time() - job_last_success_time_seconds > 7200`.

## Spring Batch

Library `spring-batch-core` 5.0.4 to 6.1.1: Spring Batch 5 on Boot 3.0 to 3.5, Spring Batch 6 on Boot 4.0 to 4.2. Batch 6 moved the execution classes to other packages, so each Probe is registered for both names; the version is not detected.

- Probe `BATCH_JOB`: hooks `org.springframework.batch.core.job.AbstractJob#execute(JobExecution)`, one run of a job; the argument is `org.springframework.batch.core.JobExecution` in Batch 5 and `org.springframework.batch.core.job.JobExecution` in Batch 6.
- Probe `BATCH_STEP`: hooks `org.springframework.batch.core.step.AbstractStep#execute(StepExecution)`, one run of a step; the argument is `org.springframework.batch.core.StepExecution` in Batch 5 and `org.springframework.batch.core.step.StepExecution` in Batch 6.
- Attributes of the Span of a job: `job.system` (`spring.batch`), `job.name`, `job.execution.id` (the id in the job repository), `job.status` (such as `COMPLETED` or `FAILED`) and `job.exit_status` (the exit code).
- Attributes of the Span of a step: `job.system`, `job.name`, `job.step.name`, `job.status`, `job.exit_status` and the counts `job.step.read_count`, `job.step.write_count`, `job.step.filter_count`, `job.step.skip_count` (skips in reading, processing and writing), `job.step.commit_count` and `job.step.rollback_count`. zico shows the Span by the name of the step.
- The Span of a job is a Root Span, or a child of the Span that launched it on the same thread, for example of an HTTP request. The Span of a step is a child of the Span of its job when it runs on the thread of the job (see the limits for partitions and splits); a job that a step launches on the same thread is a child of that step.
- Status `FAILED` or `UNKNOWN` is an error. `error.type` is the class of the first failure exception of a step; for a job with several failures it is the class of any one of them (`_OTHER` without one). Only status `COMPLETED` sets `job.last_success.time`; a stopped job is neither an error nor a success. Job parameters, execution contexts and exception messages are not recorded.
- Metrics `job.duration` and `job.last_success.time` count jobs as for `@Scheduled` methods, with `job_system="spring.batch"` and the name of the job.
- Metric `job.step.duration` (seconds, one per run of a step): Prometheus `job_step_duration_seconds` with labels `job_name`, `job_step_name` and, for failed steps, `error_type`. Zabbix keys `job.step.duration.calls[{#JOB_NAME},{#JOB_STEP_NAME}]`, `job.step.duration.errors`, `job.step.duration.time`, `job.step.duration.max`, `job.step.duration.avg1`, `job.step.duration.avg5`, `job.step.duration.avg15`, `job.step.duration.threads` with the same arguments; discovery `job.step.duration.discovery`, LLD macros `{#JOB_NAME}`, `{#JOB_STEP_NAME}`. `job.step.duration.threads` is not measured for this group and reads 0.
- Metric `job.step.items` (items, a counter, added when a step ends): Prometheus `job_step_items_total` with labels `job_name`, `job_step_name` and `job_step_item_outcome` (`read`, `written`, `filtered`, `skipped`). Zabbix key `job.step.items.count[{#JOB_NAME},{#JOB_STEP_NAME},<outcome>]`; the statistic `discovery` of the family, which the template does not use, has the LLD macros `{#JOB_NAME}`, `{#JOB_STEP_NAME}`, `{#JOB_STEP_ITEM_OUTCOME}`. The template has one item per outcome in the discovery of the steps.

Limits of Spring Batch:

- An implementation of `Job` or `Step` that does not extend `AbstractJob` or `AbstractStep` has no Span and no metric. All classes of Spring Batch extend them.
- Items, chunks and listeners have no Spans of their own.
- The minimum time `tracer.min.trace.time` applies to each step: a step shorter than it, in a job that is longer, has no Span of its own, unless it failed. The metrics count it.
- Partitions of a step, flows of a split and jobs that a launcher starts run on the `TaskExecutor` that the application configured. On the calling thread (`SyncTaskExecutor`, Batch's default) their Spans are children; on any other thread they are Root Spans, also with Probe Group `async` on, which hands off only `@Async` calls.
- The name of a partition is `<step>:<partition>`, so each partition is a step of its own in traces and metrics; `metrics.series.max` bounds the number of series. The items of a partitioned step count under each `<step>:<partition>` and again, summed, under the step itself: do not add them up.

## Spring Cloud Task

Library `spring-cloud-task-core`, in applications with `@EnableTask`: 3.0.4 on Boot 3.0 and 3.1, 3.1.3 on 3.2 and 3.3, 3.2.3 on 3.4, 3.3.2 on 3.5, 5.0.2 on 4.0 and 4.1, 5.1.0 on 4.2. The hooked class has the same members in every version.

One execution of a task is one Span: from its start, while the application context is refreshed, to its end after the runners (or at the failure of the application).

- Probe `TASK_START`: hooks `org.springframework.cloud.task.listener.TaskLifecycleListener#start()`; begins an Async Span.
- Probe `TASK_END`: hooks `TaskLifecycleListener#doTaskEnd()`; the call that ends the execution ends the Span and records the metrics. No `TaskExecutionListener` is registered.
- Attributes: `job.system` (`spring.cloud.task`), `job.name` (the name of the task, `spring.cloud.task.name` or else the name of the application), `job.execution.id` (the id in the task repository) and `job.exit_code`.
- An execution is an error when the application or a listener of the task failed, with the class of the exception as `error.type`, or when its exit code is not 0 (`_OTHER` without an exception). On Boot 3.0 the exception of a runner is recorded as `java.lang.IllegalStateException`, because Boot 3.0 wraps it in one; later versions wrap only checked exceptions.
- Metrics `job.duration` (the time between the start and the end in the task repository) and `job.last_success.time` (exit code 0 without an error) count executions as for `@Scheduled` methods, with `job_system="spring.cloud.task"` and the name of the task.
- The Span is a Root Span. With the optional Probe Group `spring.startup` on, it is a child of the `startup` Span, whose Call Tree has the calls of the runners.
- The agent sends the Span while the JVM exits, see the exit of the JVM in `install/common/tracer.md`.

Limits of Spring Cloud Task:

- The Span has no Call Tree: the calls of the runners are not in it, and a Spring Batch job that a runner launches has a trace of its own.
- The JVM of a one-shot task usually ends before a scrape or a Zabbix check reads its metrics: they arrive only when a push of the metrics falls into the life of the JVM. There is no push at exit; use the Spans.
- A task shorter than `tracer.min.trace.time` leaves a Span only when it failed.
- A start that fails before the repository has made an execution ends the Span with the exception, without a name, and is in no metric.
- An execution without an end, for example of a killed JVM, has no Span. `tracer.async.timeout` does not apply: an execution of up to 30 days keeps its Span.
- Command-line arguments, exit and error messages, and the external and parent execution ids are not recorded.

## Template

- File `templates/zabbix7/zorka_jobs.yaml`; templates `Zorka jobs` and `Zorka jobs active`; items with the totals of all jobs, discovery `job.discovery[]` with every statistic per job, discovery `job.last_success.time.discovery[]` with the time of the last success per job, discovery `job.step.duration.discovery[]` with every statistic and the four item counts per step of a Spring Batch job, discovery `job.schedule.delay.discovery[]` with every statistic of the delay per job, and discovery `job.misfires.discovery[]` with the misfires per job. `job.last_success.time.value[]` is the sum over all jobs and says nothing: use the items of each job.

## Limits

- Of Spring's own scheduling only `@Scheduled` methods and `<task:scheduled>` entries are covered. A `Runnable`, lambda or trigger task that the application registers itself with `ScheduledTaskRegistrar` or `TaskScheduler` has no method to name it by, and gets no Span and no metric.
- The delay between the planned and the actual start, overlapping runs and missed runs of `@Scheduled` methods are not recorded.
- What a misfire is, Quartz decides: a run later than the misfire threshold of the job store (`org.quartz.jobStore.misfireThreshold`, by default 5 s for a memory store set up by Spring, 60 s with Quartz's own configuration file or a JDBC store). Its misfire instruction says what happens to the run. Triggers with `MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY` are never counted.
- A Quartz job built without a fixed name (`JobBuilder` without `withIdentity`) gets a random one, so each such job is a new series of `job.duration`, `job.schedule.delay` and `job.last_success.time`. Give one-off jobs a fixed name, otherwise they fill `metrics.series.max` (default 1000), and calls beyond it count in the overflow series.
- Vetoed executions of Quartz jobs and the contents of the `JobDataMap` are not recorded, and there are no Probes for clustering or the JDBC job store itself.
- The Span of a reactive run has no Call Tree: its work runs on the threads of the Publisher.
- A reactive run whose Publisher never ends is in no metric, and its Span is dropped after `tracer.async.timeout`.
- A reactive run longer than `tracer.async.timeout` (default 300000 ms) is in the metrics but has no Span; raise that key to see such runs in traces.
- At most 10000 reactive runs can be open at a time. While that many are open (for example runs of Publishers that never end), a new reactive run of any job has no Span and is in no metric, until an open one ends.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
