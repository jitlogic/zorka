---
layout: docs
title: "Probe Group async"
short: "async"
comment: "Spring @Async calls"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 15
---

The Probe Group `async` connects Spring's `@Async` calls with the request (or other Span) that made them. The work of
an `@Async` method runs on another thread, which has no trace of its own; with this group every `@Async` call made
inside a Span is a child Span of Trace Type `async` with a full Call Tree, whatever executor runs it:
`ThreadPoolTaskExecutor`, `ThreadPoolTaskScheduler`, `SimpleAsyncTaskExecutor` or any other `Executor` bean, on platform
or virtual threads. No task, executor or Future is wrapped or replaced. Module `spring/async` registers it; its Module
Trigger is `org.springframework.aop.interceptor`, so it is created when the application uses `@Async` (or list it in
`modules`).

## Key and default

- Key `async.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `async.instrument = no` no Probe of the group is registered, and `@Async` work does not appear in traces. No data options and no obsolete keys.
- The Spans need `tracer = yes` and the local tracer (`tracer.type = local`); otherwise the Probes do nothing.

## Libraries and Boot lines

- Library Spring Framework 6.0 to 7.1 (`spring-aop`), managed on every Boot line from 3.0 to 4.2. The hooked classes have the same names and methods in every version, and no `javax` or `jakarta` type, so one set of Probes serves all of them.
- Virtual threads: from Boot 3.2 with `spring.threads.virtual.enabled = true` on JDK 21 and later. The e2e suite `runtime` runs `@Async` calls on Boot 3.0, 3.5, 4.0 and 4.2, and on virtual threads on 3.5, 4.0 and 4.2.

## Probes

- Probe `ASYNC_SUBMIT`: hooks `org.springframework.aop.interceptor.AsyncExecutionInterceptor#invoke(MethodInvocation)`, on the calling thread; hands the current Span off to the call.
- Probe `ASYNC_RUN`: hooks the body of the task that `invoke` submits, the synthetic method `AsyncExecutionInterceptor#lambda$invoke$<n>(MethodInvocation, Method)`, on the thread that runs it; begins the `async` child Span, which ends when the `@Async` method has ended.
- Probe `ASYNC_ERROR`: hooks `org.springframework.aop.interceptor.AsyncExecutionAspectSupport#handleError(Throwable, Method, Object[])`, which receives every exception of an `@Async` method; marks the `async` Span as an error, both for a method that returns a `Future` and for a `void` method, whose exception only reaches the `AsyncUncaughtExceptionHandler`.

## Trace Types and attributes

- Trace Type `async`; the Span is a child of the Span that made the call. Names are described in `install/common/names.md`.
- `code.function.name`: the `@Async` method, as `<simple class name>.<method>`, for example `MailService.send`.
- `executor.name`: the executor that ran the call: its bean name (`ThreadPoolTaskExecutor`, `ThreadPoolTaskScheduler`), else its thread-name prefix without one trailing `-` (`SimpleAsyncTaskExecutor`), else the name of the thread without its number (any other executor: thread `mail-3` gives `mail`). Boot's own executor is `applicationTaskExecutor`, and `task` with virtual threads. An unnamed thread of an unknown executor gives no attribute.
- `async.queue.wait`: the whole milliseconds between the submission of the call and its start.

## Metrics

- The group has no metrics.

## Template

- There is no Zabbix template, because the group has no metrics.

## Limits

- Only `@Async` calls get a Span. Tasks given directly to `execute` or `submit` of a Spring executor, JDK pools, `CompletableFuture.supplyAsync` and its other `...Async` methods, and Reactor schedulers get none: no Spring method encloses such a task on the thread that runs it.
- `@Async` in AspectJ mode (`@EnableAsync(mode = AdviceMode.ASPECTJ)`) is not covered.
- A call that runs on the calling thread (a caller-runs policy, `SyncTaskExecutor`) has no Span of its own: its work is in the Call Tree of the caller's Span, and its exception does not mark that Span as an error.
- An `@Async` call made outside any Span makes no Span; it counts one `ResumeMisses` in the agent diagnostics MBean.
- At most `tracer.async.max` (default 10000) calls can wait for their start at one time, and none longer than `tracer.async.timeout`; calls beyond that run without a Span (`AsyncOverflow`, `AsyncExpired`).
