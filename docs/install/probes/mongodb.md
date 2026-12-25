---
layout: docs
title: "Probe Group mongodb"
short: "mongodb"
comment: "MongoDB driver commands and connection pools, Spring Data MongoDB templates and change events"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 56
---

The Probe Group `mongodb` (Module `db/mongodb`) traces and counts the commands of the MongoDB Java driver, sync and
reactive: one `db` Span and one call of the metric `db.client.operation.duration` per command sent to the server, for
everything built on the driver, such as Spring Data MongoDB. It also exports gauges of the driver's connection pools and
makes one trace per event of a Spring Data change stream. The Module Triggers are `com.mongodb` and
`org.springframework.data.mongodb`, so the Module is created when the application loads the driver (or list it in
`modules`).

A command of the sync driver runs on the calling thread, and its Span is a child of the current one. A command of the
reactive driver has an Async Span: it begins when the command is sent and ends when the driver has the reply or the error,
in the trace of the thread that subscribed.

## Key and default

- Key `mongodb.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `mongodb.instrument = no` no Probe of the group is registered and none of its metrics is exported.
- There is no option that records values: `sql.params` has no effect here. No obsolete keys.
- With `tracer = no` the metric of the sync commands, the pool gauges and the timeouts stay. Reactive commands are not counted then, because their duration is that of the Span; the group logs one line about it.

## Libraries and Boot lines

- `org.mongodb:mongodb-driver-core` 4.8 to 5.13, managed on Boot 3.0 to 4.2, under both `mongodb-driver-sync` and `mongodb-driver-reactivestreams`.
- Spring Data MongoDB (`org.springframework.data:spring-data-mongodb`) 4.0 to 5.2, managed on Boot 3.0 to 4.2.
- There is no `javax` or `jakarta` type in the hooks. The e2e stack `data-nosql` runs against MongoDB 9.0.

## Probes

The driver classes are in the package `com.mongodb.internal.connection`, those of Spring Data in
`org.springframework.data.mongodb.core`. Each item is one hook of the group; some take more than one Probe.

- Probe `MONGO_CMD`: hooks `InternalStreamConnection#sendAndReceive` (re-entry guard `mongodb.command`), which sends a command of the sync driver and waits for its reply: Span and metric around it.
- Probe `MONGO_CMD_ASYNC`: hooks `InternalStreamConnection#sendAndReceiveAsync`; keeps the command of the reactive driver for `MONGO_CMD_ASYNC_BEGIN`. It adds no Span of its own.
- Probe `MONGO_CMD_ASYNC_BEGIN`: hooks the constructors of `NoOpCommandEventSender` and `LoggingCommandEventSender`, of which the driver makes one per command; begins the Span.
- Probes `MONGO_CMD_ASYNC_END` and `MONGO_CMD_ASYNC_ERROR`: hook the methods `sendSucceededEvent`, `sendSucceededEventForOneWayCommand` and `sendFailedEvent` of the same classes, at entry; end the Span and count the command, once.
- Probe `MONGO_POOL`: hooks the constructors of `DefaultConnectionPool`; reads the pool's gauges from then on.
- Probe `MONGO_POOL_TIMEOUT`: hooks `DefaultConnectionPool#createTimeoutException`; counts the checkouts that waited longer than `waitQueueTimeoutMS`.
- Probes `MONGO_POOL_HANDOFF`, `MONGO_POOL_HANDOFF_OPEN` and `MONGO_POOL_RESUME`: hook the constructor and `execute` of `DefaultConnectionPool$Task`, and `openAsync` and `sendAndReceiveAsync` of `DefaultConnectionPool$PooledConnection`; carry the trace of a reactive command that waits for a connection, or for a new one to open, to the thread that sends it, where an `async` Span is its parent.
- Probe `MONGO_TEMPLATE`: hooks the public methods, except `get*` and `is*`, of every implementation of `MongoOperations`, only the outermost call of a thread (re-entry guard `mongodb.template`); names the commands sent inside it. It adds no Span.
- Probe `MONGO_CHANGE_EVENT`: hooks `messaging.CursorReadingTask#emitMessage`: a Span around the listener, one per event of a change stream or tailable cursor in a `MessageListenerContainer`.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `mongodb`); `span.kind` with `tracer.distributed = yes`: `CLIENT` on commands, `COMPONENT` on change events; the agent attributes (`agent.attrs.*`, e.g. `local.service`). Names are described in `install/common/names.md`.
- Attribute `db.operation.name`: the name of the command (`find`, `insert`, `aggregate`, …). On a change event it is `changeStream` or `tailableCursor`.
- Attribute `db.collection.name`: the collection, for `find`, `insert`, `update`, `delete`, `aggregate`, `count`, `distinct`, `findAndModify`, `mapReduce`, `create`, `drop`, `createIndexes`, `dropIndexes`, `listIndexes`, `collMod` and `getMore`; absent for other commands and for an `aggregate` on the database.
- Attribute `db.namespace`: the database.
- Attributes `server.address` and `server.port`: the server the command was sent to.
- Attribute `spring.data.operation`: the template method the command was sent in, for example `insert` or `findById`.
- Attributes `error.type` and `db.response.status_code`, on a failed command: the class name of the exception and the server's error code.
- Attribute `async.queue.wait`, on the `async` Span of a reactive command: the milliseconds it waited for its connection.
- Never read: any other key or value of a command, documents, filters, updates, pipelines and replies. There is no `db.query.text`.

## Metrics

- Metric `db.client.operation.duration` (seconds, per command; shared with the other database groups): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`mongodb`), `db_namespace` (absent when longer than 64 characters), `db_operation_name`, `db_collection_name`, `server_address` and `error_type` for failed commands. Change events are not counted.
- Its Zabbix keys: `db.client.calls[mongodb,{namespace},{operation},{collection},{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, and `db.client.discovery[]`; missing trailing arguments mean any, for example `db.client.calls[mongodb,shop]`. `db.client.threads` is not measured for this group and reads 0.
- Gauges `db.client.connection.count` by `db.client.connection.state` (`used`, `idle`) and `db.client.connection.max`: Prometheus `db_client_connection_count` and `db_client_connection_max`, label `db_client_connection_pool_name`; Zabbix `db.client.connection.count[{pool},used]`, `db.client.connection.count[{pool},idle]`, `db.client.connection.max[{pool}]`, `db.client.connection.discovery[]`. The maximum is 0 for an unlimited pool, as in the driver's settings.
- Counter `db.client.connection.timeouts`: Prometheus `db_client_connection_timeouts_total`, the same label; Zabbix `db.client.connection.timeouts.count[{pool}]`, `db.client.connection.timeouts.discovery[]`.
- The pool name is `host:port` of the server: the driver keeps one pool per client and server. The gauges of a further client of the same server have a suffix (`host:port#2`); the timeouts of all of them are counted under `host:port`.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the families `db.client`, `db.client.connection` and `db.client.connection.timeouts`, shared by every database Module. The group has no template of its own.

## Limits

- No Span and no count for the commands of the driver's monitors and of authentication: `hello`, `isMaster`, `ismaster`, `saslStart`, `saslContinue`, `authenticate`, `getnonce`, `createUser`, `updateUser`, `copydbgetnonce`, `copydbsaslstart`, `copydb`.
- Pools have no gauge of pending requests or of the idle minimum and no wait time.
- Write errors that the server reports in a successful reply (`ok: 1` with `writeErrors`, for example a duplicate key) are not errors of the Span, although the driver throws an exception for them.
- The message of an exception from the server (`com.mongodb.MongoServerException` and its subclasses) is never recorded, whatever the group's switch says, because it can quote document values; class, stack trace and code are.
- An idle change stream or tailable cursor sends one `getMore` per await period, about one a second, each a Span and a count.
- Commands that a reactive pipeline sends after an earlier reply (`getMore`, retries, later batches, operations chained with `flatMap`) start on a thread of the driver and are Root Spans.
- No `spring.data.operation` for reactive templates (`ReactiveMongoOperations`), whose commands are sent after the template method has returned.
- What a change-event listener throws goes to the container's error handler, so the event's Span has no error.
- A reactive command without an end the agent sees is dropped after `tracer.async.timeout` (counted in the diagnostic `AsyncExpired`) and is not counted; one that the driver sends again after an OIDC reauthentication on another thread has no Span.
- No listener is registered with the driver, and its own Micrometer metrics are not read.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
