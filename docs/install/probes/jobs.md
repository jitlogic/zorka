---
layout: docs
title: "Probe Group jobs"
short: "jobs"
comment: "scheduled and batch jobs: Spring @Scheduled, Spring Batch"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 47
---

The Probe Group `jobs` shows the work an application starts by itself, without a request. Every run of a Spring
`@Scheduled` method is one Span of Trace Type `job` with the name of the job, and is counted with its duration, its
errors and the time of the last success, so that a job that fails, gets slow or stops running can be seen. The run of a
reactive `@Scheduled` method (one that returns a `Mono`, a `Flux` or another Publisher) lasts from the subscription to
the end of the Publisher, on whatever thread it ends. The Publisher is not wrapped, replaced or subscribed to. Every run
of a Spring Batch job is such a Span too, with a child Span per step that has the item counts of the step (see
Spring Batch below).

Two Modules register the group: `spring/scheduling` with Module Trigger `org.springframework.scheduling` and
`spring/batch` with Module Trigger `org.springframework.batch`. Each is created when the application loads classes of its
library (or list it in `modules`).

## Key and default

- Key `jobs.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jobs.instrument = no` no Probe of the group is registered, runs of `@Scheduled` methods and of Spring Batch jobs do not appear in traces, and their metrics are not exported. No data options and no obsolete keys.
- The Spans need `tracer = yes`, those of reactive methods also the local tracer (`tracer.type = local`). With `tracer = no` the metrics stay the same.

## Libraries and Boot lines

- Library Spring Framework 6.0 to 7.1 (`spring-context`), managed on every Boot line from 3.0 to 4.2. The hooked classes have the same names and methods in every version, and no `javax` or `jakarta` type, so one set of Probes serves all of them.
- Reactive `@Scheduled` methods exist from Spring Framework 6.1 (Boot 3.2).
- Library Spring Batch 5.0.4 to 6.1.1 (`spring-batch-core`), managed on every Boot line from 3.0 to 4.2; see Spring Batch below.

## Probes

The Probes of `spring/scheduling`; those of `spring/batch` are under Spring Batch below.

- Probe `SCHEDULED_RUN`: hooks `org.springframework.scheduling.support.ScheduledMethodRunnable#run()`, one run of an `@Scheduled` method or of an XML `<task:scheduled>` entry; records the Span and the metrics.
- Probe `SCHEDULED_REACTIVE_NAME`: hooks `org.springframework.scheduling.annotation.ScheduledAnnotationReactiveSupport#createSubscriptionRunnable(Method, Object, Scheduled, Supplier, List)`, called once per reactive method when its bean is made; keeps the name of the job, which later calls do not know.
- Probe `SCHEDULED_REACTIVE_BEGIN`: hooks `ScheduledAnnotationReactiveSupport$SubscribingRunnable#subscribe(TrackingSubscriber, Observation)`, the subscription of one run; begins an Async Span.
- Probe `SCHEDULED_REACTIVE_END`: hooks `onComplete()`, `onError(Throwable)` and `run()` (the cancel at shutdown) of `ScheduledAnnotationReactiveSupport$TrackingSubscriber`; the first of them ends the Span and records the metrics. A cancelled run is in no metric.

## Trace Types and attributes

- Trace Type `job`; technology attribute `job.system`, which is `spring.scheduling` (Spring Batch: `spring.batch`); attribute `job.name`. Names are described in `install/common/names.md`.
- `job.name` of an `@Scheduled` method is `<class>.<method>`, for example `ReportJobs.nightly`: the simple name of the class of the bean, without the suffix of a CGLIB proxy. For a bean behind a JDK proxy it is the simple name of the interface that declares the method.
- A run is a Root Span, or a child when it is started inside another Span. A run that throws, or whose Publisher ends with an error, has the error mark.
- A run shorter than `tracer.min.trace.time` leaves no trace unless it failed; the metrics count every run.

## Metrics

- Metric `job.duration` (seconds, one per run): Prometheus `job_duration_seconds` with labels `job_system`, `job_name` and, for failed runs, `error_type` (the class of the exception). Zabbix keys `job.calls[{#SYSTEM},{#NAME}]`, `job.errors`, `job.time`, `job.max`, `job.avg1`, `job.avg5`, `job.avg15`, `job.threads` with the same arguments; discovery `job.discovery`, LLD macros `{#SYSTEM}`, `{#NAME}`.
- Metric `job.last_success.time` (when the last run without an error ended, in seconds since 1970-01-01 UTC, a gauge): Prometheus `job_last_success_time_seconds` with labels `job_system` and `job_name`. Zabbix key `job.last_success.time.value[{#SYSTEM},{#NAME}]`; discovery `job.last_success.time.discovery`, LLD macros `{#SYSTEM}`, `{#NAME}`. A job has no series before its first success.
- An alert for a job that stopped succeeding compares the gauge with the clock, for example in Prometheus `time() - job_last_success_time_seconds > 7200`.

## Spring Batch

Library `spring-batch-core` 5.0.4 to 6.1.1: Spring Batch 5 on Boot 3.0 to 3.5, Spring Batch 6 on Boot 4.0 to 4.2. Batch 6 moved the execution classes to other packages, so each Probe is registered for both names; the version is not detected.

- Probe `BATCH_JOB`: hooks `org.springframework.batch.core.job.AbstractJob#execute(JobExecution)`, one run of a job; the argument is `org.springframework.batch.core.JobExecution` in Batch 5 and `org.springframework.batch.core.job.JobExecution` in Batch 6.
- Probe `BATCH_STEP`: hooks `org.springframework.batch.core.step.AbstractStep#execute(StepExecution)`, one run of a step; the argument is `org.springframework.batch.core.StepExecution` in Batch 5 and `org.springframework.batch.core.step.StepExecution` in Batch 6.
- Attributes of the Span of a job: `job.system` (`spring.batch`), `job.name`, `job.execution.id` (the id in the job repository), `job.status` (such as `COMPLETED` or `FAILED`) and `job.exit_status` (the exit code).
- Attributes of the Span of a step: `job.system`, `job.name`, `job.step.name`, `job.status`, `job.exit_status` and the counts `job.step.read_count`, `job.step.write_count`, `job.step.filter_count`, `job.step.skip_count` (skips in reading, processing and writing), `job.step.commit_count` and `job.step.rollback_count`. zico shows the Span by the name of the step.
- The Span of a job is a Root Span, or a child of the Span that launched it, for example of an HTTP request. The Span of a step is a child of the Span of its job; a job that a step launches is a child of that step.
- Status `FAILED` or `UNKNOWN` is an error, with the class of the first failure exception as `error.type` (`_OTHER` without one). Only status `COMPLETED` sets `job.last_success.time`; a stopped job is neither an error nor a success. Job parameters, execution contexts and exception messages are not recorded.
- Metrics `job.duration` and `job.last_success.time` count jobs as for `@Scheduled` methods, with `job_system="spring.batch"` and the name of the job.
- Metric `job.step.duration` (seconds, one per run of a step): Prometheus `job_step_duration_seconds` with labels `job_name`, `job_step_name` and, for failed steps, `error_type`. Zabbix keys `job.step.duration.calls[{#JOB_NAME},{#JOB_STEP_NAME}]`, `job.step.duration.errors`, `job.step.duration.time`, `job.step.duration.max`, `job.step.duration.avg1`, `job.step.duration.avg5`, `job.step.duration.avg15`, `job.step.duration.threads` with the same arguments; discovery `job.step.duration.discovery`, LLD macros `{#JOB_NAME}`, `{#JOB_STEP_NAME}`.
- Metric `job.step.items` (items, a counter, added when a step ends): Prometheus `job_step_items_total` with labels `job_name`, `job_step_name` and `job_step_item_outcome` (`read`, `written`, `filtered`, `skipped`). Zabbix key `job.step.items.count[{#JOB_NAME},{#JOB_STEP_NAME},<outcome>]`; discovery `job.step.items.discovery`, LLD macros `{#JOB_NAME}`, `{#JOB_STEP_NAME}`, `{#JOB_STEP_ITEM_OUTCOME}`. The template has one item per outcome in the discovery of the steps.

Limits of Spring Batch:

- An implementation of `Job` or `Step` that does not extend `AbstractJob` or `AbstractStep` has no Span and no metric. All classes of Spring Batch extend them.
- Items, chunks and listeners have no Spans of their own.
- The minimum time `tracer.min.trace.time` applies to each step: a step shorter than it, in a job that is longer, has no Span of its own, unless it failed. The metrics count it.
- A step that runs partitions on a Spring `TaskExecutor` has the Spans of its partitions as children (Probe Group `async`); on any other executor they are Root Spans.
- The name of a partition is `<step>:<partition>`, so each partition is a step of its own in traces and metrics; `metrics.series.max` bounds the number of series. The items of a partitioned step count under each `<step>:<partition>` and again, summed, under the step itself: do not add them up.

## Template

- File `templates/zabbix7/zorka_jobs.yaml`; templates `Zorka jobs` and `Zorka jobs active`; items with the totals of all jobs, discovery `job.discovery[]` with every statistic per job, discovery `job.last_success.time.discovery[]` with the time of the last success per job, and discovery `job.step.duration.discovery[]` with every statistic and the four item counts per step of a Spring Batch job. `job.last_success.time.value[]` is the sum over all jobs and says nothing: use the items of each job.

## Limits

- Only `@Scheduled` methods and `<task:scheduled>` entries are covered. A `Runnable`, lambda or trigger task that the application registers itself with `ScheduledTaskRegistrar` or `TaskScheduler` has no method to name it by, and gets no Span and no metric.
- The delay between the planned and the actual start, overlapping runs and missed runs of `@Scheduled` methods are not recorded.
- The Span of a reactive run has no Call Tree: its work runs on the threads of the Publisher.
- A reactive run whose Publisher never ends is in no metric, and its Span is dropped after `tracer.async.timeout`.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
