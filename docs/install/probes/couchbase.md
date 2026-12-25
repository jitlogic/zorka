---
layout: docs
title: "Probe Group couchbase"
short: "couchbase"
comment: "Couchbase Java SDK and Spring Data Couchbase"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 18
---

The Probe Group `couchbase` (Module `db/couchbase`) traces and counts the operations of the Couchbase Java SDK: one
`db` Span and one call of the metric `db.client.operation.duration` per key-value operation and per SQL++ query, for
the blocking, asynchronous and reactive APIs alike. A Span begins on the thread that sends the request and ends when
the SDK completes it, usually on one of its I/O threads. The Module is created by its Module Triggers
`com.couchbase.client` and `org.springframework.data.couchbase`, or listed in `modules`.

Document ids, document contents and results are never recorded, and query parameters only with `sql.params = yes`.

## Key and default

- Key `couchbase.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `couchbase.instrument = no` no Couchbase Probe is registered and the metric of the group is not exported.
- Data option `sql.params` (default no): with `yes` the named and positional parameters of SQL++ queries are recorded as `db.query.parameter.<name or index>`, at most 32 per Span and 256 characters each. Without it they are not even read.
- With `tracer = no` no Probe of the group is registered: duration and count are taken at the end of a Span.
- Messages of the SDK's exceptions (`com.couchbase.client.*`) hold the document id, so the tracer leaves them out wherever such an exception, or one that has it as a cause, is recorded; class name and stack trace stay. This is in addition to `tracer.exception.message.exclude`.

## Libraries and Boot lines

- Library `com.couchbase.client:java-client` 3.4.11 to 3.13.1 (with its `core-io` 2.4.11 to 3.13.1) and `org.springframework.data:spring-data-couchbase` 5.0.12 to 6.2.1. Neither has a `javax` or `jakarta` package.
- Managed by every Boot line, java-client and spring-data-couchbase: 3.0: 3.4.11 and 5.0.12; 3.1: 3.4.11 and 5.1.12; 3.2: 3.4.11 and 5.2.12; 3.3: 3.6.3 and 5.3.13; 3.4: 3.7.9 and 5.4.13; 3.5: 3.8.3 and 5.5.13; 4.0: 3.9.3 and 6.0.10; 4.1: 3.11.4 and 6.1.4; 4.2: 3.13.1 and 6.2.1.

## Probes

- Probe `CB_SEND`: hooks `com.couchbase.client.core.Core#send(Request)` and `#send(Request, boolean)` (re-entry guard `couchbase`), which every request passes; begins the Span of a user operation as a child of the current Span (a Root Span when there is none). A retry sends the same request again and stays in the same Span.
- Probe `CB_DONE`: hooks `com.couchbase.client.core.msg.BaseRequest#succeed(Response)`, `#fail(Throwable)` and `#cancel(CancellationReason, Function)`; ends the Span and records the metric, once per request.
- Probe `CB_QUERY_PARAMS` (registered only with `sql.params = yes`): hooks `com.couchbase.client.core.classic.query.ClassicCoreQueryOps#queryRequest` and `com.couchbase.client.core.msg.query.QueryRequest#toExecuteRequest`; keeps the parameters of a query until it is sent.
- Probe `CB_SPRING_DATA`: hooks the public methods of `org.springframework.data.couchbase.core.Executable<Op>OperationSupport$Executable<Op>Support` (re-entry guard `spring.data.couchbase`), which run the operations of `CouchbaseTemplate`; gives the Spans of the requests sent inside a call the name of the operation.
- User operations, by the request's name: `get`, `get_or_null`, `get_and_lock`, `get_and_touch`, `exists`, `get_replica`, `lookup_in`, `lookup_in_replica`, `mutate_in`, `insert`, `upsert`, `replace`, `remove`, `touch`, `unlock`, `append`, `prepend`, `increment`, `decrement` and `query`. Every other request gives no Span and no call: the SDK's own ones (configuration polling, collection lookups, pings, durability observation) and range scans.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `couchbase`); `span.kind` (`CLIENT`, with `tracer.distributed = yes`). The agent attributes (`agent.attrs.*`) are on every Span. Names are described in `install/common/names.md`.
- Attribute `db.operation.name`: the request's name of a key-value operation (`get`, `upsert`, …); the first keyword of a SQL++ statement (`SELECT`, `UPSERT`, …), `other` when it is not known.
- Attribute `db.namespace`: `<bucket>|<scope>`, for example `travel|_default`; for a query the bucket and scope it runs in, absent for a query of the cluster.
- Attribute `db.collection.name`: the collection of a key-value operation.
- Attribute `db.query.text`: the SQL++ statement as executed. Values that the application writes into the text are part of it; pass them as parameters to keep them out.
- Attribute `db.query.parameter.<key>` (only with `sql.params = yes`): the key is the name of a named parameter without `$`, or the index from 0 of a positional one.
- Attributes `server.address` and `server.port`: the node the request was last sent to; absent when it was never sent to one.
- Attribute `db.response.status_code`: the status of an answer other than success, for example `NOT_FOUND` or `EXISTS`. Such a Span is no error: the SDK decides per API whether it throws an exception.
- Attribute `error.type` on Spans that are errors: the exception's class name, `timeout` for a request the SDK timed out, `cancelled` for one cancelled for another reason.
- Attribute `spring.data.operation`: the `CouchbaseTemplate` operation the request belongs to (`findById`, `upsertById`, `findByQuery`, …).

## Metrics

- Metric `db.client.operation.duration` (seconds, per operation; shared with JDBC, LDAP and the data stores): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`couchbase`), `db_namespace` (absent when longer than 64 characters), `db_operation_name`, `db_collection_name` (absent for queries), `server_address` and `error_type` for failed calls.
- Its Zabbix keys: `db.client.calls[couchbase,{namespace},{operation},{collection},{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; missing trailing arguments mean any, for example `db.client.calls[couchbase]`. `db.client.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client`, shared by every database Module.

## Limits

- The Span of a query ends when the header of the query service's answer arrives; reading the rows is not part of it.
- Not covered: Protostellar connections (`couchbase2://`), the analytics, search, eventing and management services, and range scans.
- `spring.data.operation` is set only for the blocking `CouchbaseTemplate`; requests of reactive templates have Spans without it.
- Requests that a template call sends from another thread, as `all(...)` does after its first 256 documents, have Spans without `spring.data.operation`.
- The first run of a prepared query (`adhoc(false)`) is sent as a `PREPARE` statement: its Span has the operation `PREPARE` and no parameters.
- Calls of the query index managers (`queryIndexes()` of the cluster and of a collection) are sent as SQL++ statements, so they are recorded as query Spans and metric calls, with operations such as `CREATE` or `SELECT`; they are the exception to the management services above.
- Key-value operations of Couchbase transactions are recorded as plain key-value Spans.
- The SDK's own tracer, meter and slow-operation reports are never read or touched; retries have no attribute.
- When an answer and a timeout of the same request coincide, it is still counted once, but its Span and its call of the metric may carry an outcome the SDK dropped.
- With `couchbase.instrument = no` the messages of the SDK's exceptions are recorded like any other: exclude them with `tracer.exception.message.exclude` if they appear in other Spans.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group jdbc](jdbc.md)
