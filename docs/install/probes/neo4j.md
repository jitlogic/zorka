---
layout: docs
title: "Probe Group neo4j"
short: "neo4j"
comment: "Neo4j Java driver queries and Spring Data Neo4j templates"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 58
---

The Probe Group `neo4j` (Module `db/neo4j`) traces and counts the Cypher queries of the Neo4j Java driver: one `db` Span
and one call of the metric `db.client.operation.duration` per query, for sync, async and reactive sessions, for explicit
and managed transactions, and for everything built on them, such as Spring Data Neo4j. The Module Triggers are
`org.neo4j.driver` and `org.springframework.data.neo4j`, so the Module is created when the application loads the driver
(or list it in `modules`).

The server answers a query on the driver's own thread, so its Span is an Async Span: a child of the Span that was current
when the query was run. It begins with the run call and ends when the driver has the server's answer to it (the `RUN`
response, what the result summary calls `resultAvailableAfter`). Reading and consuming the records is not part of it.

## Key and default

- Key `neo4j.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `neo4j.instrument = no` no Probe of the group is registered and its metric is not exported.
- Data option `sql.params` (default no; shared with the other database groups): with `sql.params = yes` the parameter values of each query are attached to its Span, see below. Without it no value is read, and the messages of the driver's exceptions are left out of traces, because a message of the server can quote a property value. No obsolete keys.
- The group needs the tracer: with `tracer = no` it registers no Probe and logs one line, and there is no metric either, because the duration is that of the Span.

## Libraries and Boot lines

- The Neo4j Java driver `org.neo4j.driver:neo4j-java-driver` 5.13.0 to 6.3.0, managed on Boot 3.0 to 4.2. Up to 5.25 the driver learns the outcome of a query in other classes than from 5.28 on; both sets of Probes are registered, and each matches nothing with the other drivers.
- Spring Data Neo4j (`org.springframework.data:spring-data-neo4j`) 7.0 to 8.2, managed on Boot 3.0 to 4.2.
- There is no `javax` or `jakarta` type in the hooks. The e2e stack `data-nosql` runs against Neo4j 2026.11 (Community).

## Probes

- Probe `NEO4J_RUN`: hooks the public `runAsync` and `runRx` methods of `org.neo4j.driver.internal.async.NetworkSession` and `…async.UnmanagedTransaction`, where every API of the driver ends (re-entry guard `neo4j`); begins the Span on the calling thread, and ends it when the call throws.
- Probe `NEO4J_SLOT_A` (driver 5.13 to 5.25): hooks `runInAutoCommitTransaction` and `runInUnmanagedTransaction` of every `org.neo4j.driver.internal.messaging.BoltProtocol`; keeps the query for the thread while it is sent.
- Probe `NEO4J_HANDLER_A` (driver 5.13 to 5.25): hooks the constructor of `org.neo4j.driver.internal.handlers.RunResponseHandler`, built inside that call; the handler takes over the query's Span, with the server.
- Probe `NEO4J_HANDLER_B` (driver 5.28 and 6.x): hooks the constructors of `internal.cursor.ResultCursorImpl` and of the `RunRxResponseHandler` classes of `NetworkSession` and `UnmanagedTransaction`; as `NEO4J_HANDLER_A`.
- Probe `NEO4J_DONE`: hooks the outcome methods of these handlers, at entry: `onSuccess` and `onFailure` of `RunResponseHandler`, `onRunSummary`, `onError` and `onIgnored` of the others; ends the Span and counts the query. Only the first outcome counts: a later failure of reading the records adds nothing.
- Probe `NEO4J_SPRING_DATA`: hooks `count`, `deleteAll`, `deleteAllById`, `deleteById`, `deleteByIdWithVersion`, `existsById`, `findAll`, `findAllById`, `findById`, `findOne`, `save` and `saveAll` of every implementation of `org.springframework.data.neo4j.core.Neo4jOperations`, only the outermost call of a thread (re-entry guard `spring.data.neo4j`); names the queries run inside it. It adds no Span.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `neo4j`); `span.kind` `CLIENT` with `tracer.distributed = yes`; the agent attributes (`agent.attrs.*`, e.g. `local.service`). Names are described in `install/common/names.md`.
- Attribute `db.query.text`: the Cypher text as it was run, with its `$name` parameters. Values that the application writes into the text are part of it.
- Attribute `db.operation.name`: the first keyword of the Cypher (`MATCH`, `CREATE`, `MERGE`, …), `other` when it is not known.
- Attributes `server.address` and `server.port`: the server of the connection the query was sent on; absent when the run call itself failed.
- Attribute `spring.data.operation`: the template method the query was run in, for example `save` or `findById`.
- Attribute `error.type`: the class name of the exception, or `ignored` for a query that the server ignored after an earlier failure on the connection (driver 5.28 and later; before, the class of the earlier failure).
- Attribute `db.response.status_code`: the code of the server's error, for example `Neo.ClientError.Statement.SyntaxError`; absent for the exceptions the driver makes itself.
- Attributes `db.query.parameter.{name}`, only with `sql.params = yes`: the parameters of the query by name, at most 32 values of at most 256 characters each. Lists and maps show as their class name. Values never go into a metric.

## Metrics

- Metric `db.client.operation.duration` (seconds, per query; shared with the other database groups): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`neo4j`), `db_operation_name`, `server_address` and `error_type` for failed queries. It has no `db_namespace` and no `db_collection_name`.
- Its Zabbix keys: `db.client.calls[neo4j,{namespace},{operation},{collection},{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; missing trailing arguments mean any, for example `db.client.calls[neo4j]`. `db.client.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client`, shared by every database Module. The group has no template of its own.

## Limits

- No database name (`db.namespace`): the hooked objects do not hold it.
- No Spans for `BEGIN`, `COMMIT`, `ROLLBACK` and for the driver's own queries (cluster routing). A managed transaction that is retried shows its queries again.
- A query that fails before it can be sent, because no connection can be had, gets no Span and is not counted: its entry is dropped after `tracer.async.timeout` (counted in the diagnostic `AsyncExpired`). The application still gets the error.
- Two runs of the same `Query` object at the same time give one Span.
- From driver 6.1 an auto-commit query that the driver repeats by itself is one Span, that of the failed first attempt.
- No `spring.data.operation` for the reactive template (`ReactiveNeo4jTemplate`), for `saveAs`, `saveAllAs` and the fluent template API.
- The driver's own Observation and metrics API is not used, and there are no pool metrics.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
