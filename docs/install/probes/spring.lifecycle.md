---
layout: docs
title: "Probe Group spring.lifecycle"
short: "spring.lifecycle"
comment: "Spring Boot lifecycle and health"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 83
---

The Probe Group `spring.lifecycle` shows how long a Spring Boot application took to start, whether it is ready, its
liveness and readiness, and what its health indicators last answered and how long they take: all of it as metrics. A
failed start or an application that refuses traffic can be alerted on without a call of the actuator from outside; health
is seen only when something asks for it (the application, its actuator endpoint or a Kubernetes probe). Module
`spring/lifecycle` registers it; its Module Trigger is `org.springframework.boot`, so
it is created in every Spring Boot application (or list it in `modules`). It needs no Span and works with `tracer = no`.

## Key and default

- Key `spring.lifecycle.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `spring.lifecycle.instrument = no` no Probe is registered and no metric of the group is exported to Prometheus or Zabbix. No data options and no obsolete keys.

## Libraries and Boot lines

- Library Spring Boot (`org.springframework.boot:spring-boot`) 3.0 to 4.2: the run listeners and the availability bean. Boot lines 3.0 to 4.2: managed. There is no `javax` or `jakarta` package in these classes.
- Library Spring Boot Actuator (`org.springframework.boot:spring-boot-actuator`, with `spring-boot-actuator-autoconfigure` for the adapters of reactive indicators) on Boot 3.0 to 3.5: the health indicators of `org.springframework.boot.actuate.health`. Boot lines 3.0 to 3.5: managed.
- Library Spring Boot Health (`org.springframework.boot:spring-boot-health`) on Boot 4.0 to 4.2: the health indicators of `org.springframework.boot.health.contributor`. Boot lines 4.0 to 4.2: managed.

## Probes

- Probe `SPRING_RUN_STARTING`: hooks `org.springframework.boot.SpringApplicationRunListeners#starting`; the application is not ready.
- Probe `SPRING_RUN_STARTED`: hooks `org.springframework.boot.SpringApplicationRunListeners#started(ConfigurableApplicationContext, Duration)`; records the time Boot took to start, the number of its `Started ... in N seconds` log line.
- Probe `SPRING_RUN_READY`: hooks `org.springframework.boot.SpringApplicationRunListeners#ready(ConfigurableApplicationContext, Duration)`, at return, so after the listeners of `ApplicationReadyEvent`; records the time until ready and that the application is ready. A run whose ready listener throws is not ready, and neither is a run whose context was closed before (by an `ApplicationRunner`, for example): Boot publishes no `ApplicationReadyEvent` for it, and nothing is recorded. Nor is a run recorded whose ready listener closes the context (a job that does its work there and ends): Boot has published the event, but the Probe reads the context when the listeners have returned, and a closed context is not ready. `spring.application.ready` stays 0 and `spring.application.ready.time` is not set.
- Probe `SPRING_RUN_FAILED`: hooks `org.springframework.boot.SpringApplicationRunListeners#failed`; the application is not ready.
- Probe `SPRING_AVAILABILITY`: hooks `org.springframework.boot.availability.ApplicationAvailabilityBean#onApplicationEvent(AvailabilityChangeEvent)`; records each change of `LivenessState` and `ReadinessState`. States of types of the application's own are left out.
- Probe `SPRING_HEALTH`: hooks, in every class that implements `HealthIndicator` and declares them, `health()` and `getHealth(boolean)` under Boot 3 (`org.springframework.boot.actuate.health`), `health()` and `health(boolean)` under Boot 4 (`org.springframework.boot.health.contributor`), and so Boot's adapters of reactive indicators (the anonymous classes of `HealthEndpointConfiguration$AdaptedReactiveHealthContributors` under Boot 3, `ReactiveHealthIndicatorAdapter` under Boot 4); records the status and the duration of the check. A check that calls another indicator on the same thread counts once, under the outer one.
- The agent never calls `health()` or an endpoint and registers no listener or indicator: the health metrics show the checks that the application, its actuator endpoint or a Kubernetes probe ask for, when they ask.

## Trace Types and attributes

- No Span and no Trace Type. The metric labels are `spring.availability.type` (`liveness`, `readiness`) and `spring.health.contributor`, described in `install/common/names.md`.
- The label of a contributor is derived from the class of the indicator: the simple name, without a proxy suffix (`$$SpringCGLIB$$0`) and without a trailing `HealthIndicator`, first letter lower case (`DiskSpaceHealthIndicator` is `diskSpace`, `PingHealthIndicator` is `ping`). An anonymous class has the name of the class around it, an adapter of a reactive indicator that of the indicator. The class of a JDK proxy (an interface proxy, as Spring AOP makes with `spring.aop.proxy-target-class = false`) is named by a number that changes from run to run, so a proxy of Spring AOP has the label of its target; a JDK proxy whose target cannot be read (a handler of the application's own, a target source that holds no target) is `proxy`. No bean name or id is used, so the number of series is bounded by the classes of the application.

## Metrics

- Metric `spring.application.started.time` (seconds, a gauge): Prometheus `spring_application_started_time_seconds`; Zabbix key `spring.application.started.time.value`.
- Metric `spring.application.ready.time` (seconds, a gauge): Prometheus `spring_application_ready_time_seconds`; Zabbix key `spring.application.ready.time.value`.
- Metric `spring.application.ready` (a gauge, 1 ready, 0 not): Prometheus `spring_application_ready`; Zabbix key `spring.application.ready.value`.
- Metric `spring.application.availability` (a gauge): 1 for liveness `CORRECT` and readiness `ACCEPTING_TRAFFIC`, 0 for `BROKEN` and `REFUSING_TRAFFIC`: Prometheus `spring_application_availability` with label `spring_availability_type`; Zabbix keys `spring.application.availability.value[{#TYPE}]` and `spring.application.availability.discovery`, LLD macro `{#TYPE}`.
- Metric `spring.health.status` (a gauge): 1 when the last check found the status `UP`, 0 for any other status and for a thrown exception; a check that returns no `Health` (allowed on Boot 4) leaves it as it was: Prometheus `spring_health_status` with label `spring_health_contributor`; Zabbix keys `spring.health.status.value[{#CONTRIBUTOR}]` and `spring.health.status.discovery`, LLD macro `{#CONTRIBUTOR}`.
- Metric `spring.health.check.duration` (seconds, a call metric with `error.type`): Prometheus `spring_health_check_duration_seconds_bucket`, `_count` and `_sum` with label `spring_health_contributor`; Zabbix keys `spring.health.check.duration.calls[{#CONTRIBUTOR}]`, `spring.health.check.duration.errors`, `spring.health.check.duration.time`, `spring.health.check.duration.max`, `spring.health.check.duration.avg1`, `spring.health.check.duration.avg5`, `spring.health.check.duration.avg15`, `spring.health.check.duration.threads` with the same argument; discovery `spring.health.check.duration.discovery`, LLD macro `{#CONTRIBUTOR}`.
- A gauge has no series until its first observation.

## Template

- File `templates/zabbix7/zorka_spring_lifecycle.yaml`; templates `Zorka spring.lifecycle` and `Zorka spring.lifecycle active`; items of the two start times, the ready flag, liveness and readiness, and the totals of the health metrics (the total of `spring.health.status` is the number of contributors that were `UP`), with discovery of availability types, contributor statuses and contributor check statistics.

## Limits

- Pure `ReactiveHealthIndicator`s asked by the reactive (WebFlux) health endpoint are not observed: their result reaches only the subscriber of the `Mono`, which the agent does not wrap or subscribe to. In servlet applications they are observed through Boot's adapters, and blocking indicators are observed in WebFlux applications too.
- Indicators written as lambdas are not observed.
- The label is the class-derived one, which may differ from the key of `/actuator/health` (`DataSourceHealthIndicator` is `dataSource`, not `db`). All instances of a class share one label; the last check wins.
- Of several runs of `SpringApplication` in one JVM (parent and child contexts, a bootstrap context) the last one wins.
- No health groups, no aggregated status, no Spans of lifecycle or health checks. Boot 2 is not tested.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
