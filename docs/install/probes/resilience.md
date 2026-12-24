---
layout: docs
title: "Probe Group resilience"
short: "resilience"
comment: "spring-retry and Spring Framework retry"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 65
---

The Probe Group `resilience` shows what an application retries: every operation of spring-retry and of the retry of
Spring Framework 7, by annotation (`@Retryable`) or through a `RetryTemplate` the application calls itself, counted
with its attempts and its outcome, and described by `retry.*` attributes on the current Span. No Span is opened for an
operation, and nothing is registered on a template: no listener, no wrapper.

Module `spring/resilience` registers the group; its Module Triggers are `org.springframework.retry`,
`org.springframework.core.retry` and `org.springframework.resilience` (or list it in `modules`).

## Key and default

- Key `resilience.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `resilience.instrument = no` no Probe of the group is registered and its metrics are not exported. No data options and no obsolete keys.
- The metrics need no tracer; the Span attributes need `tracer = yes`.

## Libraries and Boot lines

- Library spring-retry 2.0.4 to 2.0.13, managed on the Boot lines 3.0 to 3.5 and paired with the version table on 4.x.
- Library Spring Framework 7.0 and later (`spring-core`, `spring-context`), Boot 4.0 and later.

## Probes

- Probe `SPRING_RETRY_CLOSE`: hooks `org.springframework.retry.support.RetryTemplate#close(RetryPolicy, RetryContext, RetryState, boolean)`, which the template calls once at the end of every operation; records the operation from its `RetryContext`: the label of `@Retryable`, the attempts and the outcome. A stateful operation (a `RetryState`) is left out.
- Probe `FW_RETRY_EXECUTE`: hooks `org.springframework.core.retry.RetryTemplate#execute(Retryable)`; one operation, `success` when it returns and `exhausted` when it throws, named after the `Retryable`.
- Probe `FW_RETRY_COUNT`: hooks `org.springframework.core.retry.RetryTemplate$MutableRetryState#increaseRetryCount()`, which the template calls before each retry; counts the retries of the running operation.

## Trace Types and attributes

- No Trace Type of its own: the attributes go on the Span that was current when the operation ran, for example the `http` server Span of the request. Without one only the metrics are fed. Names are described in `install/common/names.md`.
- `retry.system`: `spring.retry` or `spring.framework`.
- `retry.name`: the operation. spring-retry: the label of `@Retryable`, else the library's default label (the qualified method name; its generic signature before spring-retry 2.0.6), and `unnamed` for a `RetryTemplate` the application calls itself. Spring Framework: the name of the `Retryable` without its package, so `MailService.send` for `@Retryable`.
- `retry.attempts`: the attempts, the first one included.
- `retry.outcome`: `success`, `exhausted` (no attempt succeeded, also an interrupted back-off) or `recovered` (spring-retry: a `@Recover` method or recovery callback answered).
- Of nested operations each is counted, and on the Span they share the attributes are those of the one that ends last, the outer one.

## Metrics

- Metric `retry.calls` (operations, a counter): Prometheus `retry_calls_total` with labels `retry_system`, `retry_name`, `retry_outcome`; Zabbix keys `retry.calls.count[{#SYSTEM},{#NAME},{#OUTCOME}]` and `retry.calls.discovery`.
- Metric `retry.attempts` (their attempts, a counter): Prometheus `retry_attempts_total` with labels `retry_system`, `retry_name`; Zabbix keys `retry.attempts.count[{#SYSTEM},{#NAME}]` and `retry.attempts.discovery`.
- An operation that succeeds at once is counted too: the retries are `retry_attempts_total` less `retry_calls_total`, summed over the outcomes.

## Template

- File `templates/zabbix7/zorka_resilience.yaml`; templates `Zorka resilience` and `Zorka resilience active`; the items `retry.calls.count[]` and `retry.attempts.count[]` with all operations and attempts, and the discoveries `retry.calls.discovery[]` and `retry.attempts.discovery[]` with an item per label set.

## Limits

- Stateful retry of spring-retry is not recorded: a stateful `@Retryable` and spring-retry's `@CircuitBreaker` return to the caller after each failed attempt.
- Reactive methods (returning a `Publisher`) with the `@Retryable` of Spring Framework are not recorded: they retry inside Reactor and never reach a `RetryTemplate`.
- Back-off times, single attempts and the classes of the exceptions are not recorded.
- A spring-retry call that a `RetryListener` vetoes in `open` counts as a `success` with one attempt: at the end of the operation it cannot be told apart. An operation that was refused its first attempt is not recorded.
- A lambda `Retryable` (also the one of `RetryTemplate.invoke`) is named after its class, for example `MailService$$Lambda`; on JDK 17 with the JVM's number, which differs from run to run.
- Libraries that retry through these templates (Spring AMQP, Spring for Apache Kafka, Spring AI) are counted too, mostly as `unnamed`.
- Spring Framework operations nested deeper than 16 on one thread are not recorded.
- A subclass of spring-retry's `RetryTemplate` that overrides `close` without calling it, and other implementations of Spring Framework's `RetryOperations`, are not covered.
