---
layout: docs
title: "Probe Group async"
short: "async"
comment: "Spring @Async calls, thread pools and rejected tasks"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 15
---

The Probe Group `async` connects Spring's `@Async` calls with the request (or other Span) that made them. The work of
an `@Async` method runs on another thread, which has no trace of its own; with this group every `@Async` call made
inside a Span is a child Span of Trace Type `async` with a full Call Tree, whatever executor runs it:
`ThreadPoolTaskExecutor`, `ThreadPoolTaskScheduler`, `SimpleAsyncTaskExecutor` or any other `Executor` bean, on platform
or virtual threads. No task, executor or Future is wrapped or replaced.

The group also shows the state of Spring's thread pools: the threads, the queue and the completed tasks of every
`ThreadPoolTaskExecutor` and `ThreadPoolTaskScheduler` (those of Spring Integration included) and of the pools that
`ThreadPoolExecutorFactoryBean` and `ScheduledExecutorFactoryBean` make, as gauges; and it counts the tasks that
an executor rejected.

Module `spring/async` registers the group; its Module Triggers are `org.springframework.aop.interceptor`,
`org.springframework.scheduling.concurrent` and `org.springframework.core.task`, so it is created in nearly every Spring
application (or list it in `modules`).

## Key and default

- Key `async.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `async.instrument = no` no Probe of the group is registered, `@Async` work does not appear in traces, and there are no executor metrics. No data options and no obsolete keys.
- The Spans need `tracer = yes` and the local tracer (`tracer.type = local`); otherwise the Probes of `@Async` calls do nothing. The gauges and the counter need no tracer.

## Libraries and Boot lines

- Library Spring Framework 6.0 to 7.1 (`spring-aop`, `spring-context`, `spring-core`), managed on every Boot line from 3.0 to 4.2. The hooked classes have the same names in every version, and no `javax` or `jakarta` type, so one set of Probes serves all of them; `submitListenable` exists in 6.x only (removed in 7.0).
- Virtual threads: from Boot 3.2 with `spring.threads.virtual.enabled = true` on JDK 21 and later. The e2e suite `runtime` runs `@Async` calls on Boot 3.0, 3.5, 4.0 and 4.2, and on virtual threads on 3.5, 4.0 and 4.2.

## Probes

- Probe `ASYNC_SUBMIT`: hooks `org.springframework.aop.interceptor.AsyncExecutionInterceptor#invoke(MethodInvocation)`, on the calling thread; hands the current Span off to the call.
- Probe `ASYNC_RUN`: hooks the body of the task that `invoke` submits, the synthetic method `AsyncExecutionInterceptor#lambda$invoke$<n>(MethodInvocation, Method)`, on the thread that runs it; begins the `async` child Span, which ends when the `@Async` method has ended.
- Probe `ASYNC_ERROR`: hooks `org.springframework.aop.interceptor.AsyncExecutionAspectSupport#handleError(Throwable, Method, Object[])`, which receives every exception of an `@Async` method; marks the `async` Span as an error, both for a method that returns a `Future` and for a `void` method, whose exception only reaches the `AsyncUncaughtExceptionHandler`.
- Probe `EXECUTOR_TRACK`: hooks `org.springframework.scheduling.concurrent.ExecutorConfigurationSupport#initialize()`, at its return; tracks the JDK `ThreadPoolExecutor` it made, for the gauges. The application's thread reads nothing of the pool.
- Probe `EXECUTOR_REJECTED`: hooks the public methods `execute`, `submit`, `submitListenable`, `submitCompletable`, `schedule`, `scheduleAtFixedRate` and `scheduleWithFixedDelay` of `ThreadPoolTaskExecutor`, `ThreadPoolTaskScheduler` (`org.springframework.scheduling.concurrent`) and `org.springframework.core.task.SimpleAsyncTaskExecutor`; counts a call that ends with a `TaskRejectedException`, once even when these methods call each other. The application gets the same exception. A rejected `@Async` call passes here too.

## Trace Types and attributes

- Trace Type `async`; the Span is a child of the Span that made the call. Names are described in `install/common/names.md`.
- `code.function.name`: the `@Async` method, as `<simple class name>.<method>`, for example `MailService.send`.
- `executor.name`: the executor that ran the call: its bean name (`ThreadPoolTaskExecutor`, `ThreadPoolTaskScheduler`), else its thread-name prefix without one trailing `-` (`SimpleAsyncTaskExecutor`), else the name of the thread without its number (any other executor: thread `mail-3` gives `mail`). Boot's own executor is `applicationTaskExecutor`, and `task` with virtual threads. An unnamed thread of an unknown executor gives no attribute.
- `async.queue.wait`: the whole milliseconds between the submission of the call and its start.

## Metrics

The label `executor.name` (Prometheus `executor_name`, LLD macro `{#NAME}`) is the bean name (`applicationTaskExecutor`,
`taskScheduler`), else the thread-name prefix without one trailing `-`. In the gauges, a second live pool of the same name gets `#2`; `executor.rejected` has no such suffix, pools of one name share one series.

- Metric `executor.active` (threads that run a task, a gauge): Prometheus `executor_active`; Zabbix key `executor.active[{#NAME}]`.
- Metric `executor.pool.size` (threads the pool holds, a gauge): Prometheus `executor_pool_size`; Zabbix key `executor.size[{#NAME}]`.
- Metric `executor.pool.max` (the most threads it may hold, a gauge): Prometheus `executor_pool_max`; Zabbix key `executor.max[{#NAME}]`.
- Metric `executor.queue` (tasks waiting in the queue, a gauge): Prometheus `executor_queue`; Zabbix key `executor.queue[{#NAME}]`. The queue of a scheduler holds its delayed and periodic tasks.
- Metric `executor.completed` (tasks completed since the pool was made, a gauge): Prometheus `executor_completed`; Zabbix key `executor.completed[{#NAME}]`.
- The pools of these five gauges are listed by the Zabbix key `executor.discovery`.
- Metric `executor.rejected` (rejected tasks, a counter): Prometheus `executor_rejected_total`; Zabbix keys `executor.rejected.count[{#NAME}]` and `executor.rejected.discovery`; `executor.rejected.count[]` is the sum over all executors. An executor has no series before its first rejection; one without any name has that of its class.
- The gauges are read once per `metrics.interval`, on the agent's collector thread. The pool's getters for active, size and completed take the pool's internal lock (`mainLock`) for one pass over its threads: there is no other public source. The pool itself takes that lock when a thread starts or exits, not when it queues a task. The maximum and the queue size of a `ThreadPoolTaskExecutor` take no lock; the queue size of a scheduler takes the lock of its queue for a moment.

## Template

- File `templates/zabbix7/zorka_async.yaml`; templates `Zorka async` and `Zorka async active`; the item `executor.rejected.count[]` with all rejected tasks, discovery `executor.discovery[]` with item prototypes for the five gauges of each pool, and discovery `executor.rejected.discovery[]` with the rejected tasks of each executor.

## Limits

- Only `@Async` calls get a Span. Tasks given directly to `execute` or `submit` of a Spring executor, JDK pools, `CompletableFuture.supplyAsync` and its other `...Async` methods, and Reactor schedulers get none: no Spring method encloses such a task on the thread that runs it.
- `@Async` in AspectJ mode (`@EnableAsync(mode = AdviceMode.ASPECTJ)`) is not covered.
- A call that runs on the calling thread (a caller-runs policy, `SyncTaskExecutor`) has no Span of its own: its work is in the Call Tree of the caller's Span, and its exception does not mark that Span as an error.
- An `@Async` call made outside any Span makes no Span; it counts one `ResumeMisses` in the agent diagnostics MBean.
- At most `tracer.async.max` (default 10000) calls can wait for their start at one time, and none longer than `tracer.async.timeout`; calls beyond that run without a Span (`AsyncOverflow`, `AsyncExpired`).
- `SimpleAsyncTaskExecutor` has no pool, so it has rejections only, no gauges. It rejects: once closed (from Spring 6.1); at its concurrency limit with `setRejectTasksWhenLimitReached(true)` (from 6.2.6), or after the wait set with `setConcurrencyAccessTimeout` (from 7.1.1), or when the caller is interrupted while it waits there, or the limit is 0 (from 7.0.4); with a concurrency limit, when the thread of a task cannot start (from 6.2.13). All are counted.
- `executor.pool.max` of a `ThreadPoolTaskScheduler` is 2147483647: the JDK's scheduled pool has no maximum, and never grows past its configured size.
- JDK pools that no Spring bean made (`Executors.newFixedThreadPool`, `ForkJoinPool`, an executor inside a `ConcurrentTaskExecutor`) have neither gauges nor rejections.
- A task that the application's own `RejectedExecutionHandler` handles (caller runs, discard) is not rejected here. With a caller-runs policy, a rejection inside a task that the submitting thread runs, and which the task catches, is not counted.
- A pool stopped and started again (Spring 6.1 and later) stays the same instance and keeps its series. A second `initialize()` makes a new pool, e.g. a `@Bean` method that calls `executor.initialize()`, after which Spring calls it again (`afterPropertiesSet()`). The first pool then shows as an idle series under its thread-name prefix (its class name, e.g. `ThreadPoolTaskExecutor`, when none is set) until it is garbage collected; when both have the same name (prefix `mail-`, bean `mail`), the live one has `#2`.
