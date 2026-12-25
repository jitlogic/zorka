---
layout: docs
title: "Probe Group resilience"
short: "resilience"
comment: "Retries, circuit breakers and limiters"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 65
---

The Probe Group `resilience` shows how an application guards its calls: what it retries, what its circuit breakers
let through and what its limiters admit.

- Retries: every operation of spring-retry, of the retry of Spring Framework 7 (by annotation, `@Retryable`, or through a `RetryTemplate` the application calls itself) and of a Resilience4j `Retry` is counted with its attempts and its outcome, and described by `retry.*` attributes on the current Span. No Span is opened for an operation.
- Circuit breakers: every synchronous call through a Resilience4j `CircuitBreaker` and every Hystrix command is a `breaker` Span with the state of the breaker and the outcome, and is counted; the state of each Resilience4j breaker is a gauge.
- Limiters: `@ConcurrencyLimit` of Spring Framework 7 (calls in progress, the wait to be admitted, permitted and rejected calls), the semaphore `Bulkhead` and the `RateLimiter` of Resilience4j (permits left, permitted and rejected calls). They are metrics only: no Span and no attribute.

Nothing is registered on the application's objects: no listener, no event consumer, no wrapper.

Three Modules register the group:

- Module `spring/resilience`; its Module Triggers are `org.springframework.retry`, `org.springframework.core.retry` and `org.springframework.resilience`.
- Module `libs/resilience4j`; its Module Trigger is `io.github.resilience4j`.
- Module `libs/hystrix`; its Module Trigger is `com.netflix.hystrix`.

Without automatic loading list them in `modules`.

## Key and default

- Key `resilience.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `resilience.instrument = no` no Probe of the group is registered and its metrics are not exported. No data options and no obsolete keys.
- The metrics need no tracer; the Span attributes need `tracer = yes`.

## Libraries and Boot lines

- Library spring-retry 2.0.4 to 2.0.13, managed on the Boot lines 3.0 to 3.5 and paired with the version table on 4.x.
- Library Spring Framework 7.0 and later (`spring-core`, `spring-context`), Boot 4.0 and later; `@ConcurrencyLimit` from 7.0.4 on.
- Library Resilience4j 2.0.2 to 2.4.0 (`resilience4j-circuitbreaker`, `resilience4j-retry`, `resilience4j-bulkhead`, `resilience4j-ratelimiter`, and `resilience4j-kotlin` for the coroutine calls of a circuit breaker), paired with the version table on every line; called directly, through `@CircuitBreaker` and `@Retry`, or through Spring Cloud CircuitBreaker.
- Library Hystrix 1.x: no Boot 3 or 4 line manages or pairs it, so it has no end-to-end tests.

## Probes

- Probe `SPRING_RETRY_CLOSE`: hooks `org.springframework.retry.support.RetryTemplate#close(RetryPolicy, RetryContext, RetryState, boolean)`, which the template calls once at the end of every operation; records the operation from its `RetryContext`: the label of `@Retryable`, the attempts and the outcome. A stateful operation (a `RetryState`) is left out.
- Probe `FW_RETRY_EXECUTE`: hooks `org.springframework.core.retry.RetryTemplate#execute(Retryable)`; one operation, `success` when it returns and `exhausted` when it throws, named after the `Retryable`.
- Probe `FW_RETRY_COUNT`: hooks `org.springframework.core.retry.RetryTemplate$MutableRetryState#increaseRetryCount()`, which the template calls before each retry; counts the retries of the running operation.
- Probe `R4J_CB_INIT`: hooks the constructors of `io.github.resilience4j.circuitbreaker.internal.CircuitBreakerStateMachine`; tracks the breaker for the gauge `breaker.state`.
- Probe `R4J_CB_ACQUIRE`: hooks `CircuitBreakerStateMachine#acquirePermission()`, which every synchronous decorator calls first; begins the `breaker` Span when it returns, unless the permission is a coroutine's (see `R4J_CB_SUSPEND`). When it throws, the call was `rejected`: the Span begins and ends at once.
- Probe `R4J_CB_TRY_ACQUIRE`: hooks `CircuitBreakerStateMachine#tryAcquirePermission()`, the first call of the asynchronous decorators; counts a refusal as `rejected`.
- Probe `R4J_CB_SUCCESS`: hooks `CircuitBreakerStateMachine#onSuccess(long, TimeUnit)`; counts a `success` and ends the Span.
- Probe `R4J_CB_ERROR`: hooks `CircuitBreakerStateMachine#onError(long, TimeUnit, Throwable)`; counts an `error` and ends the Span with the exception. Exceptions the breaker is told to ignore are errors too: the caller got them.
- Probe `R4J_CB_RESULT`: hooks `CircuitBreakerStateMachine#onResult(long, TimeUnit, Object)`; a result the breaker records as a failure is an `error`.
- Probe `R4J_CB_TRANSITION`: hooks the `transitionTo…State` methods and `reset()` of `CircuitBreakerStateMachine`, which the breaker calls for its own transitions too; counts each call that changed the state.
- Probe `R4J_CB_SUSPEND`: hooks `CircuitBreakerKt#executeSuspendFunction(CircuitBreaker, Function2, Function1, Continuation)` of `resilience4j-kotlin` (package `io.github.resilience4j.kotlin.circuitbreaker`), in which every suspend function and decorator ends and which a resumption enters again; keeps the permission and the outcome of the coroutine apart from the other calls of the thread.
- Probe `R4J_CB_FLOW`: the same for `invokeSuspend(Object)` of `FlowCircuitBreakerKt$circuitBreaker$1`, which asks for the permission of `Flow<T>.circuitBreaker(…)`.
- Probe `R4J_CB_FLOW_END`: the same for `invokeSuspend(Object)` of `FlowCircuitBreakerKt$circuitBreaker$1$source$1`, which tells the breaker the outcome of the flow.
- Probe `R4J_RETRY_COMPLETE`: hooks `io.github.resilience4j.retry.internal.RetryImpl$ContextImpl#onComplete()`; records an operation that ends with a result: `success`, or `exhausted` when every attempt gave a result to be retried.
- Probe `R4J_RETRY_ERROR`: hooks `onError(Exception)` and `onRuntimeError(RuntimeException)` of the same class; records an operation that ends with an exception, `exhausted`.
- Probe `FW_LIMIT_INIT`: hooks the constructor of `org.springframework.resilience.annotation.ConcurrencyLimitBeanPostProcessor$ResilienceConcurrencyThrottleInterceptor`, the throttle of one `@ConcurrencyLimit`; tracks it for the gauge `concurrency_limit.in_progress`.
- Probe `FW_LIMIT_ACQUIRE`: hooks `org.springframework.util.ConcurrencyThrottleSupport#beforeAccess()`; times the wait to be admitted and counts the call: `permitted` when it returns, `rejected` when it throws. A throttle without a name, such as an executor's, is left alone.
- Probe `R4J_BULKHEAD_INIT`: hooks the constructors of `io.github.resilience4j.bulkhead.internal.SemaphoreBulkhead`; tracks the bulkhead for the gauge `bulkhead.available_permits`.
- Probe `R4J_BULKHEAD_TRY`: hooks `SemaphoreBulkhead#tryAcquirePermission()`, the one decision of every call: `true` is `permitted`, `false` is `rejected`.
- Probe `R4J_RL_INIT`: hooks the constructors of `AtomicRateLimiter` and `SemaphoreBasedRateLimiter` (package `io.github.resilience4j.ratelimiter.internal`); tracks the limiter for the gauge `ratelimiter.available_permits`.
- Probe `R4J_RL_ACQUIRE`: hooks `acquirePermission(int)` of both classes and `AtomicRateLimiter#reservePermission(int)`: `true` or a time to wait is `permitted`, `false` or `-1` is `rejected`.
- Probe `HYSTRIX_COMMAND_OUT`: hooks `com.netflix.hystrix.HystrixCommand#execute()`; a `breaker` Span on the caller's thread, and the count of the command.
- Probe `HYSTRIX_COMMAND_IN`: hooks `run()` of the commands of hystrix-javanica (another class with `hystrix.command.class`) and of OpenFeign; a `breaker` Span on the thread that runs the command.

## Trace Types and attributes

- Trace Type `breaker`, a circuit breaker call; names are described in `install/common/names.md`:
  - `breaker.system`: `resilience4j` or `hystrix`.
  - `breaker.name`: the name of the breaker; the command key of a Hystrix command.
  - `breaker.group`: the command group (Hystrix only).
  - `breaker.state`: the state before the call: `closed`, `open`, `half_open`, `disabled`, `forced_open` or `metrics_only`; `closed` or `open` for Hystrix, on the caller's Span.
  - `breaker.outcome`: `success`, `error` or `rejected` (Hystrix: also refused by a full pool or semaphore; a fallback does not change the outcome), on the caller's Span.
  - `error.type`: the class of the exception, `CallNotPermittedException` for a call the breaker refused, `_OTHER` for a result recorded as a failure.
- The `breaker` Span of Resilience4j is an Async Span: it is a child of the Span that was current at the call, and it has no Call Tree. The protected call itself, and the Spans it opens, stay in the Span of the request, beside the `breaker` Span.
- Retried operations have no Trace Type of their own: the `retry.*` attributes go on the Span that was current when the operation ran, for example the `http` server Span of the request. Without one only the metrics are fed.
- `retry.system`: `spring.retry`, `spring.framework` or `resilience4j`.
- `retry.name`: the operation. spring-retry: the label of `@Retryable`, else the library's default label (the qualified method name; its generic signature before spring-retry 2.0.6), and `unnamed` for a `RetryTemplate` the application calls itself. Spring Framework: the name of the `Retryable` without its package, so `MailService.send` for `@Retryable`. Resilience4j: the name of the `Retry` instance.
- `retry.attempts`: the attempts, the first one included.
- `retry.outcome`: `success`, `exhausted` (no attempt succeeded, also an interrupted back-off, and for Resilience4j an exception that is not to be retried) or `recovered` (spring-retry: a `@Recover` method or recovery callback answered).
- Of nested operations each is counted, and on the Span they share the attributes are those of the one that ends last, the outer one.

## Metrics

- Metric `retry.calls` (operations, a counter): Prometheus `retry_calls_total` with labels `retry_system`, `retry_name`, `retry_outcome`; Zabbix keys `retry.calls.count[{#SYSTEM},{#NAME},{#OUTCOME}]` and `retry.calls.discovery`.
- Metric `retry.attempts` (their attempts, a counter): Prometheus `retry_attempts_total` with labels `retry_system`, `retry_name`; Zabbix keys `retry.attempts.count[{#SYSTEM},{#NAME}]` and `retry.attempts.discovery`.
- An operation that succeeds at once is counted too: the retries are `retry_attempts_total` less `retry_calls_total`, summed over the outcomes.
- Metric `breaker.calls` (calls offered to a breaker, a counter): Prometheus `breaker_calls_total` with labels `breaker_system`, `breaker_name`, `breaker_outcome`; Zabbix keys `breaker.calls.count[{#SYSTEM},{#NAME},{#OUTCOME}]` and `breaker.calls.discovery`. A call that ends without an outcome is not counted (see Limits), so the sum can be less than the number of calls.
- Metric `breaker.transitions` (changes of the state, a counter; Resilience4j only): Prometheus `breaker_transitions_total` with labels `breaker_system`, `breaker_name`, `breaker_state` (the new state); Zabbix keys `breaker.transitions.count[{#SYSTEM},{#NAME},{#STATE}]` and `breaker.transitions.discovery`.
- Metric `breaker.state` (the state, a gauge read on every collection cycle; Resilience4j only): Prometheus `breaker_state` with label `breaker_name`; Zabbix keys `breaker.state[{#NAME}]` and `breaker.discovery`. Values: 0 closed, 1 open, 2 half-open, 3 disabled, 4 forced open, 5 metrics only.
- Metric `concurrency_limit.in_progress` (calls admitted and not finished, a gauge read on every collection cycle): Prometheus `concurrency_limit_in_progress` with label `concurrency_limit_name`; Zabbix keys `concurrency_limit.in_progress[{#NAME}]` and `concurrency_limit.discovery`. The name is `<Class>.<method>` for an annotated method and `<Class>` for an annotated class.
- Metric `concurrency_limit.wait.duration` (the time to be admitted or rejected, a call metric): Prometheus `concurrency_limit_wait_duration_seconds_count` and `_sum` with labels `concurrency_limit_name` and, for a rejected call, `error_type`; Zabbix keys `concurrency_limit.wait.duration.calls[{#NAME}]`, `concurrency_limit.wait.duration.errors`, `concurrency_limit.wait.duration.time`, `concurrency_limit.wait.duration.max`, `concurrency_limit.wait.duration.avg1`, `concurrency_limit.wait.duration.avg5`, `concurrency_limit.wait.duration.avg15`, `concurrency_limit.wait.duration.threads` with the same argument and `concurrency_limit.wait.duration.discovery`. `concurrency_limit.wait.duration.threads` is not measured for this group and reads 0.
- Metric `concurrency_limit.calls` (a counter): Prometheus `concurrency_limit_calls_total` with labels `concurrency_limit_name`, `concurrency_limit_outcome` (`permitted` or `rejected`); Zabbix keys `concurrency_limit.calls.count[{#NAME},{#OUTCOME}]` and `concurrency_limit.calls.discovery`.
- Metric `bulkhead.available_permits` (a gauge): Prometheus `bulkhead_available_permits` with label `bulkhead_name`; Zabbix keys `bulkhead.available_permits[{#NAME}]` and `bulkhead.discovery`.
- Metric `bulkhead.calls` (a counter): Prometheus `bulkhead_calls_total` with labels `bulkhead_name`, `bulkhead_outcome` (`permitted` or `rejected`); Zabbix keys `bulkhead.calls.count[{#NAME},{#OUTCOME}]` and `bulkhead.calls.discovery`.
- Metric `ratelimiter.available_permits` (a gauge): Prometheus `ratelimiter_available_permits` with label `ratelimiter_name`; Zabbix keys `ratelimiter.available_permits[{#NAME}]` and `ratelimiter.discovery`.
- Metric `ratelimiter.calls` (requests for permission, a counter): Prometheus `ratelimiter_calls_total` with labels `ratelimiter_name`, `ratelimiter_outcome` (`permitted` or `rejected`); Zabbix keys `ratelimiter.calls.count[{#NAME},{#OUTCOME}]` and `ratelimiter.calls.discovery`.

## Template

- File `templates/zabbix7/zorka_resilience.yaml`; templates `Zorka resilience` and `Zorka resilience active`. Items with the totals: `retry.calls.count[]`, `retry.attempts.count[]`, `breaker.calls.count[]`, `breaker.transitions.count[]`, `concurrency_limit.calls.count[]`, `bulkhead.calls.count[]`, `ratelimiter.calls.count[]` and `concurrency_limit.wait.duration.*[]`. A discovery with an item per label set for each family: `retry.calls`, `retry.attempts`, `breaker`, `breaker.calls`, `breaker.transitions`, `concurrency_limit`, `concurrency_limit.wait.duration`, `concurrency_limit.calls`, `bulkhead`, `bulkhead.calls`, `ratelimiter` and `ratelimiter.calls`.

## Limits

- Stateful retry of spring-retry is not recorded: a stateful `@Retryable` and spring-retry's `@CircuitBreaker` return to the caller after each failed attempt.
- Reactive methods (returning a `Publisher`) with the `@Retryable` of Spring Framework are not recorded: they retry inside Reactor and never reach a `RetryTemplate`.
- Back-off times, single attempts and the classes of the exceptions are not recorded.
- A spring-retry call that a `RetryListener` vetoes in `open` counts as a `success` with one attempt. An operation that was refused its first attempt is not recorded.
- A lambda `Retryable` (also the one of `RetryTemplate.invoke`) is named after its class, for example `MailService$$Lambda`; on JDK 17 with the JVM's number, which differs from run to run.
- The application can choose `retry.name` (the `label` of `@Retryable`, `Retryable.getName()`, the name of a Resilience4j `Retry`): keep ids out of it. Each distinct name adds series to `retry.calls` and `retry.attempts`, until `metrics.series.max` (default 1000) is reached; the rest is counted together in the overflow series. A Spring Framework operation with a null or empty name is recorded as `unnamed`.
- Libraries that retry through these templates (Spring AMQP, Spring for Apache Kafka, Spring AI) are counted too, mostly as `unnamed`.
- Spring Framework operations nested deeper than 16 on one thread are not recorded.
- A subclass of spring-retry's `RetryTemplate` that overrides `close` without calling it, and other implementations of Spring Framework's `RetryOperations`, are not covered.
- Resilience4j circuit breaker calls through `CompletionStage`, `Future`, Reactor and RxJava decorators are counted but have no `breaker` Span: their outcome may come on another thread. Retries of `CompletionStage`, Reactor, RxJava and coroutines are not covered.
- The outcome of such a call can end the `breaker` Span of another call of the same breaker on that thread: when it completes inside a synchronous call, or on a pooled thread where an earlier call threw a `java.lang.Error`. The counters do not depend on this match.
- A Resilience4j circuit breaker call that ends without an outcome is not counted, for example a `Future` that nobody reads, that was cancelled before it was read or whose `get` is interrupted; a Reactor or RxJava call cancelled before its first element; a cancelled coroutine call, or one whose exception its `ignoreThrowablePredicate` accepts. A Reactor or RxJava stream cancelled after an element is a `success`, and a coroutine call cancelled where its `ignoreThrowablePredicate` does not accept the cancellation (always so in `executeSuspendFunctionAndRecordCancellationError`) an `error`.
- Coroutine calls of `resilience4j-kotlin` (`executeSuspendFunction`, `decorateSuspendFunction` and the `Flow` operator) are counted but have no `breaker` Span, also when they do not suspend; a refused one is a `rejected` Span. Except in the two cases below, their outcome does not end the Span of another call, and a synchronous call inside the block or the flow keeps its own.
- First case: a synchronous call of the same breaker inside the block of `executeSuspendFunction` that throws a `java.lang.Error` has no outcome of its own. When the coroutine ends before it next suspends, its outcome ends the Span of that call.
- Second case: while a coroutine call asks for its permission, Resilience4j may run event consumers on the same thread (`onStateTransition` when an open breaker turns half-open, `onCallNotPermitted`). The first permitted synchronous circuit breaker call of such a consumer, of any breaker, has no `breaker` Span. If the coroutine call is then permitted, it begins one itself, which ends with its own outcome or is dropped, never with the outcome of another coroutine call; a `CompletionStage`, `Future`, Reactor or RxJava call of the same breaker that completes inside the block can end it. The counters do not depend on this match.
- An event consumer that changes the state of the same Resilience4j breaker again during a transition distorts `breaker.transitions`: the first change is not counted, and the last state may be counted twice. Changes of other breakers are counted.
- A synchronous Resilience4j call that throws a `java.lang.Error` has no outcome in the library: it is not counted, and its Span is dropped.
- `breaker.state` on a Span is the state before the call, so the first trial call after the wait of an open breaker shows `open`.
- Resilience4j breakers of the same name in several registries are `name`, `name#2`, … in the gauge, but share the counters.
- More than 8 Resilience4j calls open inside each other on one thread (running coroutine code counts as one): the outermost ones have no Span; they are counted.
- A fallback around a Resilience4j `Retry` or `CircuitBreaker` (`fallbackMethod`, `Decorators.withFallback`, Spring Cloud CircuitBreaker) runs outside it and does not change the outcome.
- `@ConcurrencyLimit` needs Spring Framework 7.0.4 or later: the throttles of 7.0.0 to 7.0.3 carry no name. Reactive methods and the concurrency limit of executors (`SimpleAsyncTaskExecutor`, `SyncTaskExecutor`) are not covered.
- The wait of `@ConcurrencyLimit` includes taking the throttle's lock; a wait that is interrupted ends as `rejected` only if the limit is still reached when the thread wakes, else the call is `permitted`. A method with an unbounded limit (`-1`) is `permitted` with a wait of about 0, and its `concurrency_limit.in_progress` stays 0.
- The thread-pool Bulkhead of Resilience4j is not covered.
- A request for several permits is one decision. A call whose event consumer throws is not counted.
- Limiters with equal names (Resilience4j instances of several registries; for `@ConcurrencyLimit`, several beans of one class or overloaded methods) are `name`, `name#2`, … in the gauge, but share the counters.
- `ratelimiter.available_permits` of an `AtomicRateLimiter` is negative while reservations wait.
