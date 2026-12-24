---
layout: docs
title: "Quartz Scheduler"
short: "Quartz"
comment: "task scheduler for Java"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 40
doc-idx-3: 30
---

Quartz support Module `libs/quartz` enables tracing and statistics for quartz jobs.
With quartz support enabled agent will instrument `execute()` method of all classes that
implement `org.quartz.Job` interface.

Module `libs/quartz` is created automatically when Quartz classes are loaded (its Module Trigger is `org.quartz`),
or can be listed in `modules` in `zorka.properties`. Optionally adjust quartz specific options.

### Tracing Quartz Jobs

Quartz jobs tracing will enable automatically when tracer is enabled (`tracer = yes`). Administrator
can disable tracing quartz jobs using `quartz.trace` option and adjust minimum job execution time
using `quartz.trace.time` option. Agent will submit job excecution traces along with basic information
extracted from job scheduler data structures:

![Trace list containing entries representing quartz jobs](/screenshots/QUARTZ_TRACE_LIST.png)

### Monitoring quartz with zabbix

Basic job execution statistics are also aggregated, as the metric `job.duration` (labelled by `job.system`, which is
`quartz`, and `job.name`), and can be collected using Zabbix: `job.calls|errors|time|max|avg1|avg5|avg15|threads[quartz,<job>]`
(without the job name: all jobs) and the discovery key `job.discovery`, which lists the jobs by name:

![Zabbix items for quartz](/screenshots/QUARTZ_ZABBIX.png)

The Zabbix templates for quartz are in `templates/zabbix7/zorka_jobs.yaml`, with those of all jobs (see
[jobs](../probes/jobs.md)).

### Configuration options for Quartz

The following quartz-related properties in `zorka.properties` can be set (along with default values):

* `quartz.trace = ${tracer}` - enables or disables tracing of quartz jobs;

* `quartz.trace.time = ${tracer.min.trace.time}` - minimum execution time for traced quartz jobs to
be submitted as standalone traces;

* `quartz.stats = yes` - enables or disables aggregation of quartz-related statistics;

* `quartz.stats.mbean` - obsolete and ignored (logs a warning when set): statistics are the metric `job.duration`;

