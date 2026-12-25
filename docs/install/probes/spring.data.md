---
layout: docs
title: "Probe Group spring.data"
short: "spring.data"
comment: "Spring Data repositories of any store, Data JDBC aggregates, Data REST"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 85
---

The Probe Group `spring.data` (Module `db/springdata`) shows the repository calls of an application: one `db` Span per
call of a Spring Data repository method, whatever the store, around the Spans of the statements or commands it causes,
and its duration per repository and method. Calls of reactive repository methods are counted per repository and method,
without a Span. It also names the aggregate operations of Spring Data JDBC and the repository behind a Spring Data REST
request. It registers no `RepositoryMethodInvocationListener` and reads no
Micrometer timer.

The Module is created by its Module Triggers `org.springframework.data.repository`, `org.springframework.data.jdbc.core`
and `org.springframework.data.rest.webmvc`, or listed in `modules`, for example `modules = init, db/springdata`. It
creates the Modules `jdbc` and `http`, whose Spans it annotates.

## Key and default

- Key `spring.data.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `spring.data.instrument = no` no Probe of the group is registered and its metrics are not exported. No data options and no obsolete keys.
- The metrics need no tracer, the count of reactive calls included; the Spans and attributes need `tracer = yes`. The attributes on JDBC Spans and `spring.data.statement.count` also need group `jdbc`.

## Libraries and Boot lines

- Library Spring Data Commons 3.0 to 4.2 (`spring-data-commons`), managed by every Boot line from 3.0 to 4.2: the repositories of every store. Tested end to end with Spring Data JPA, JDBC, MongoDB, R2DBC and reactive MongoDB; the repositories of other stores go through the same hook.
- Library Spring Data JDBC 3.0 to 4.2 (`spring-data-jdbc`): the aggregate operations.
- Library Spring Data REST 4.0 to 5.2 (`spring-data-rest-webmvc`): the repository of a request.

## Probes

- Probe `SD_REPOSITORY`: hooks `org.springframework.data.repository.core.support.RepositoryMethodInvoker#invoke`, which every call of a repository proxy goes through once; a `db` Span and a record of the repository metric. A reactive call (a method that returns a Reactive Streams, RxJava, Kotlin `Flow` or Mutiny type, or a Kotlin `suspend` function) gets neither.
- Probe `SD_REACTIVE_REPOSITORY`: the same hook; one count per reactive call, nothing for any other call.
- Probe `SD_QUERY_KIND`: hooks `execute` of every `org.springframework.data.repository.query.RepositoryQuery`; the kind of the query on the Span of its repository call.
- Probes `SD_AGGREGATE`, `SD_AGGREGATE_ARG2`: hook the operations of every `org.springframework.data.jdbc.core.JdbcAggregateOperations` (its getters excluded), by the argument that names the entity; the operation and entity as attributes, and a record of the aggregate metric. An operation run inside another one (`save` in `saveAll`) is part of the outer one.
- Probe `SD_REST`: hooks `org.springframework.data.rest.webmvc.config.RootResourceInformationHandlerMethodArgumentResolver#resolveArgument`; the repository and entity of the request on its HTTP server Span.

## Trace Types and attributes

- Trace Type `db`. The Span has no `db.system.name`: that is on the Spans of the store below it.
- `spring.data.repository.name`, `spring.data.repository.method`: the simple name of the repository interface and the method, on the Span of the call and on the JDBC Spans run inside it; the name also on the HTTP server Span of a Data REST request.
- `code.function.name`: the full name of the interface and the method.
- `spring.data.query.kind`: `derived`, `declared`, `native`, `named`, `procedure` or `other` for a query method; `fragment` for a method of the base class (`findById`, `save` and the other CRUD methods) or of a custom implementation.
- `spring.data.statement.count`: the JDBC executions run inside the call, when there were any.
- `spring.data.aggregate.operation`, `spring.data.entity.name`: a Data JDBC aggregate operation and the simple name of its entity, on the Span around the operation (the repository Span inside a repository) and on the JDBC Spans run inside it. The entity is absent when the operation is given nothing but an `Iterable`, which is never iterated. The entity is also on the HTTP server Span of a Data REST request.
- `error.type`: the class of the exception a call threw.
- `span.kind`: `COMPONENT` on the repository Span, when `tracer.distributed` is on.
- Names are described in `install/common/names.md`.

## Metrics

- Metric `spring.data.repository.invocation.duration` (a call metric, seconds, with `error.type`), labels `spring.data.repository.name` and `spring.data.repository.method`: Prometheus `spring_data_repository_invocation_duration_seconds_count` and `spring_data_repository_invocation_duration_seconds_sum`; Zabbix keys `spring.data.repository.calls[{#NAME},{#METHOD}]`, `spring.data.repository.errors`, `spring.data.repository.time`, `spring.data.repository.max`, `spring.data.repository.avg1`, `spring.data.repository.avg5`, `spring.data.repository.avg15` and `spring.data.repository.threads` with the same arguments, and `spring.data.repository.discovery`. `spring.data.repository.threads` is not measured for this group and reads 0.
- Metric `spring.data.repository.reactive.invocations` (a counter of reactive calls), labels `spring.data.repository.name` and `spring.data.repository.method`: Prometheus `spring_data_repository_reactive_invocations_total`; Zabbix keys `spring.data.repository.reactive.count[{#NAME},{#METHOD}]` and `spring.data.repository.reactive.discovery`.
- Metric `spring.data.aggregate.operation.duration` (a call metric, seconds, with `error.type`), labels `spring.data.entity.name` and `spring.data.aggregate.operation`: Prometheus `spring_data_aggregate_operation_duration_seconds_count` and `spring_data_aggregate_operation_duration_seconds_sum`; Zabbix keys `spring.data.aggregate.calls[{#NAME},{#OPERATION}]`, `spring.data.aggregate.errors`, `spring.data.aggregate.time`, `spring.data.aggregate.max`, `spring.data.aggregate.avg1`, `spring.data.aggregate.avg5`, `spring.data.aggregate.avg15` and `spring.data.aggregate.threads` with the same arguments, and `spring.data.aggregate.discovery`. `spring.data.aggregate.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_spring_data.yaml`; templates `Zorka spring.data` and `Zorka spring.data active`; the `spring.data.repository.*[]`, `spring.data.repository.reactive.count[]` and `spring.data.aggregate.*[]` items with the totals, and discovery `spring.data.repository.discovery[]`, `spring.data.repository.reactive.discovery[]` and `spring.data.aggregate.discovery[]` with item prototypes.

## Limits

- Reactive repositories are counted only: no Span and no duration, as their calls return before the store work runs. The Spans of their store work are those of the store's group.
- A reactive call is counted when the method is called, whether its publisher is then subscribed to never, once or often. Errors are not told apart.
- The transaction of a CRUD method is begun and committed around the repository call: its `COMMIT` or `ROLLBACK` Span is beside the repository Span, not below it, and is not in the duration.
- A method that returns a `Stream`, a `CompletableFuture` or a lazily loaded page is measured until it returns, not until its result is consumed. Default methods of a repository interface get no Span of their own; the repository methods they call do.
- When several aggregate operations run in one Span, the attributes of the last one stay.
- Repositories generated ahead of time (Spring Data AOT) run their queries as `fragment`.
- Repositories of the same simple name in different packages share a series.
- Data REST: events, validation errors and conflicts are not recorded. Query texts, ids, arguments and entity contents are never recorded.
- The statement, entity and flush counts of Hibernate are those of group `jpa`.
