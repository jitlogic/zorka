---
layout: docs
title: "Probe Group cassandra"
short: "cassandra"
comment: "Cassandra java-driver requests and Spring Data Cassandra templates"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 16
---

The Probe Group `cassandra` (Module `db/cassandra`) traces and counts the CQL requests of the Cassandra java-driver: one
`db` Span and one call of the metric `db.client.operation.duration` per request, for the sync, async and reactive APIs of
`CqlSession` alike and for everything built on them, such as Spring Data Cassandra. The Module Triggers are
`com.datastax.oss.driver` and `org.springframework.data.cassandra`, so the Module is created when the application loads
the driver (or list it in `modules`).

A request completes on the driver's own thread, so its Span is an Async Span: a child of the Span that was current when
the request was made, ended when the driver has the result or the error. Callbacks of the application that run on the
result are not part of its time.

## Key and default

- Key `cassandra.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `cassandra.instrument = no` no Probe of the group is registered and its metric is not exported.
- Data option `sql.params` (default no; shared with the other database groups): with `sql.params = yes` the values of simple and bound statements are attached to the Span, see below. Without it no value is read. No obsolete keys.
- The group needs the tracer: with `tracer = no` it registers no Probe and logs one line, and there is no metric either, because the duration is that of the Span.

## Libraries and Boot lines

- The java-driver 4.15.0 to 4.19.4, under both of its Maven groups, which ship the same Java packages: `com.datastax.oss:java-driver-core` 4.15.0 to 4.17.0, managed on Boot 3.0 to 3.2, and `org.apache.cassandra:java-driver-core` 4.18.1 to 4.19.4, managed on Boot 3.3 to 4.2. The hooked members have the same names in all of them.
- Spring Data Cassandra (`org.springframework.data:spring-data-cassandra`) 4.0 to 5.2, managed on Boot 3.0 to 4.2.
- There is no `javax` or `jakarta` type in the hooks. The e2e stack `data-nosql` runs against Cassandra 5.0.

## Probes

- Probe `CASSANDRA_REQUEST`: hooks the private `com.datastax.oss.driver.internal.core.cql.CqlRequestHandler#scheduleTimeout(Duration)`, which the driver runs once per request, on the calling thread, just before it sends the request; begins the Span with the attributes of the statement.
- Probe `CASSANDRA_RESULT`: hooks the private `CqlRequestHandler#setFinalResult`, at entry; records the node that answered, ends the Span and counts the request.
- Probe `CASSANDRA_ERROR`: hooks the private `CqlRequestHandler#setFinalError`, at entry; as `CASSANDRA_RESULT`, with the error. Only the first end of a request counts: speculative executions and late errors add nothing.
- Probe `CASSANDRA_TEMPLATE`: hooks the public methods, except `get*` and `is*`, of every implementation of `CassandraOperations` and `AsyncCassandraOperations` (package `org.springframework.data.cassandra.core`) and of `CqlOperations` and `AsyncCqlOperations` (`org.springframework.data.cassandra.core.cql`), only the outermost call of a thread (re-entry guard `cassandra.template`); names the requests made inside it. It adds no Span.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `cassandra`); `span.kind` `CLIENT` with `tracer.distributed = yes`; the agent attributes (`agent.attrs.*`, e.g. `local.service`). Names are described in `install/common/names.md`.
- Attribute `db.query.text`: the CQL of a simple statement as the application wrote it, or of a bound statement as it was prepared, with its `?` and `:name` markers. Values that the application writes into the text are part of it. A batch has no text.
- Attribute `db.operation.name`: the first keyword of the CQL (`SELECT`, `INSERT`, …), `BATCH INSERT` for a batch of one operation, `BATCH` for a mixed one, `other` when it is not known.
- Attribute `db.operation.batch.size`: the number of statements of a batch.
- Attribute `db.namespace`: the keyspace of the statement, else that of the prepared statement's first column, else that of the session.
- Attribute `db.collection.name`: the table, for bound statements only, from the prepared statement's columns.
- Attributes `server.address` and `server.port`: the node that answered, or whose error ended the request; absent when the driver names none (all nodes failed or unavailable, client timeout).
- Attribute `cassandra.consistency.level`: the consistency level in lower case (`local_quorum`), when it is set on the statement itself.
- Attribute `spring.data.operation`: the template method the request was made in, for example `insert` or `selectOneById`.
- Attribute `error.type`: the class name of the exception, on a failed request.
- Attributes `db.query.parameter.{key}`, only with `sql.params = yes`: the values of a simple or bound statement, keyed by their 0-based index or their name; at most 32 values of at most 256 characters each. Variables that are not set and the values of a batch are left out. Values never go into a metric.

## Metrics

- Metric `db.client.operation.duration` (seconds, per request; shared with the other database groups): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`cassandra`), `db_namespace` (absent when longer than 64 characters), `db_operation_name`, `db_collection_name` (bound statements), `server_address` and `error_type` for failed requests.
- Its Zabbix keys: `db.client.calls[cassandra,{namespace},{operation},{collection},{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; missing trailing arguments mean any, for example `db.client.calls[cassandra,shop]`. `db.client.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client`, shared by every database Module. The group has no template of its own.

## Limits

- No Spans for the preparation of statements, for the driver's own queries (control connection, schema, `USE`), for DSE graph and continuous paging requests, and none per attempt: retries and speculative executions are inside the Span of their request. Each further page of a result is a request of its own.
- The table is known for bound statements only: it is never parsed from the CQL of a simple statement, and a batch has none.
- No `spring.data.operation` for the reactive templates (`ReactiveCassandraOperations`), which make their requests after the template method has returned.
- For the fluent API (`query(…)`, `insert(…)`, `update(…)`, `delete(…)` with a class, and in Spring Data Cassandra 5.x also `query(String)` and `query(Statement)`) and `CassandraBatchOperations.execute`, `spring.data.operation` is the `CqlTemplate` method that makes the request (`query`, `queryForStream`, `queryForResultSet`), not the name of the operation called. The exception is `count()` or `exists()` called directly on `query(String)` or `query(Statement)`: it is `select`.
- No `server.address` for nodes behind an SNI proxy (cloud secure connect bundles).
- A request that the application cancels, or that is open when its session is closed, has no end the agent sees: its Span is dropped after `tracer.async.timeout` (counted in the diagnostic `AsyncExpired`) and the request is not counted.
- No `RequestTracker` is registered, the driver's own Micrometer and Dropwizard metrics are not read, and there are no pool metrics.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
