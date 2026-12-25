---
layout: docs
title: "Probe Group graphql"
short: "graphql"
comment: "Spring GraphQL executions on GraphQL Java"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 25
---

The Probe Group `graphql` traces and counts the GraphQL executions of Spring GraphQL: every execution is one `graphql`
Span under the Span of its transport (the `http` server Span of a request to `/graphql`), with the operation's type and
name, and is counted in one duration metric by operation. Module `libs/graphql` registers it; its Module Trigger is
`org.springframework.graphql`, so it is created when the application loads Spring GraphQL (or list it in `modules`).
The HTTP transport on servlet stacks and on WebFlux, the WebSocket transport and RSocket all run the same hooks; e2e
scenarios run GraphQL over servlet HTTP.

## Key and default

- Key `graphql.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `graphql.instrument = no` no GraphQL Probe is registered and `graphql.server.request.duration` is not exported.
- The group needs the tracer: with `tracer = no` no GraphQL Probe is registered either, because the Span and the metric are taken when Spring GraphQL builds its response, on another thread than the one the execution started on (Async Spans). No data options and no obsolete keys.

## Libraries and Boot lines

- Library Spring GraphQL (`spring-graphql`) 1.1 to 2.1 on GraphQL Java (`graphql-java`) 19 to 26; the hooked classes and members have the same names on all of them. There is no `javax` or `jakarta` package in GraphQL Java or Spring GraphQL, so one Probe serves every Boot line.
- Managed on every Boot line: 3.0 Spring GraphQL 1.1.7 / GraphQL Java 19.5, 3.1 1.2.6 / 20.8, 3.2 1.2.9 / 21.5, 3.3 1.3.5 / 22.3, 3.4 1.3.7 / 22.4, 3.5 1.4.6 / 24.3, 4.0 and 4.1 2.0.8 / 25.2, 4.2 2.1.1 / 26.2.

## Probes

- Probe `GRAPHQL_EXECUTE`: hooks `graphql.GraphQL#executeAsync(ExecutionInput)`, which every other `execute` method of `GraphQL` ends in, only the outermost call of a thread (re-entry guard `graphql`, so an execution that a data fetcher starts inside another adds nothing); begins the `graphql` Span, keyed by that `ExecutionInput`, as a child of the Span current on the thread (a trace of its own when there is none), and remembers the execution for the thread until `executeAsync` returns.
- Probe `GRAPHQL_OPERATION`: hooks the private `graphql.execution.Execution#executeOperation(ExecutionContext, Object, OperationDefinition)`, which runs once the document parsed and validated and the operation was selected; puts the operation's type and name on the Span of the thread's execution.
- Probe `GRAPHQL_RESPONSE`: hooks the constructor `org.springframework.graphql.support.DefaultExecutionGraphQlResponse(ExecutionInput, ExecutionResult)`, which Spring GraphQL calls with the very input it gave `executeAsync` once the result is there; ends the Span with the result's errors and records the metric. Spring GraphQL 1.3 and later turn an execution that fails with a GraphQL error into such a response too. A transport response built again from the same input (`WebGraphQlResponse`, `transform`) counts nothing more.

## Trace Types and attributes

- Trace Type `graphql`; attributes `graphql.operation.type` (`query`, `mutation` or `subscription`, when an operation was selected), `graphql.operation.name` (the operation's name, when it has one); for a result with errors `graphql.operation.error_count` (the number of errors) and `error.type` (the classification of the first error, for example `ValidationError`, `InvalidSyntax` or Spring's `INTERNAL_ERROR`, `BAD_REQUEST`; `_OTHER` without one), and the Span is an error; the agent attributes (`agent.attrs.*`, e.g. `local.service`, `host.name`, `process.pid`). Names are described in `install/common/names.md`.
- A GraphQL error never changes the transport Span: GraphQL over HTTP answers with status 200 and the errors in the body.

## Metrics

- Metric `graphql.server.request.duration` (seconds, one per execution, with the Span's duration): Prometheus `graphql_server_request_duration_seconds` with labels `graphql_operation_type` and `graphql_operation_name` (and `error_type`, as on the Span, for executions with errors). An unnamed operation, and an execution with no operation selected (a document that does not parse or validate), has the name `(anonymous)`; the type label is absent when no operation was selected.
- Zabbix keys `graphql.server.calls[{#TYPE},{#NAME}]`, `graphql.server.errors`, `graphql.server.time`, `graphql.server.max`, `graphql.server.avg1`, `graphql.server.avg5`, `graphql.server.avg15`, `graphql.server.threads` with the same arguments, and `graphql.server.discovery`, LLD macros `{#TYPE}`, `{#NAME}`; missing arguments sum all series (`graphql.server.calls[]` counts every execution). `graphql.server.threads` is not measured for this group and reads 0.
- Operation names come from the client's document, so the number of series is bounded only by `metrics.series.max`; executions beyond it are counted in the overflow series (`otel.metric.overflow=true`).

## Template

- File `templates/zabbix7/zorka_graphql.yaml`; templates `Zorka graphql` and `Zorka graphql active`; items with the totals of `graphql.server` and the discovery rule `graphql.server.discovery[]` with every statistic per operation type and name.

## Limits

- Not covered: data fetchers, DataLoader and `@BatchMapping` timing (fetcher work stays in the Call Tree), subscription stream lifetime, active subscriptions and cancellations (a subscription's Span ends when its result publisher is built), persisted-query ids, and GraphQL Java without Spring GraphQL (a hand-built `GraphQL` or Netflix DGS: the Span ends in Spring GraphQL's response).
- The document (`graphql.document`), the variables, aliases and response data are never read or recorded. The group registers no GraphQL `Instrumentation`, does not touch Spring GraphQL's observation support and wraps no future or publisher.
- An execution whose future fails without a response (an exception that is not a GraphQL error) leaves its Span to `tracer.async.timeout`: it is dropped and counted as an expired Async Span, not in the metric. On Spring GraphQL 1.1 and 1.2 (Boot 3.0 to 3.2) no failed future gets a response, GraphQL errors included.
- The Spring GraphQL client (`HttpGraphQlClient`, `WebSocketGraphQlClient`) is not covered: its calls get no `graphql` Span and no `graphql.server` metric.
- With an asynchronous `PreparsedDocumentProvider` the operation runs on another thread than `executeAsync`: the Span then has no type and name, and the metric counts the execution as `(anonymous)` without type.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
