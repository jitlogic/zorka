---
layout: docs
title: "Probe Group infinispan"
short: "infinispan"
comment: "Infinispan Hot Rod cache operations"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 41
---

The Probe Group `infinispan` (Module `db/infinispan`) traces and counts the operations of the Infinispan Hot Rod
client on a `RemoteCache`: one `db` Span and one call of the metric `db.client.operation.duration` per operation. Sync
methods are a Span of the calling thread; single-key async methods are an Async Span that ends when the answer arrives.
Keys and values are never recorded.

The Module is created by its Module Trigger `org.infinispan.client.hotrod`, or listed in `modules`, for example
`modules = init, db/infinispan`.

## Key and default

- Key `infinispan.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `infinispan.instrument = no` no Infinispan Probe is registered and the metric of the group is not exported.
- The group needs the tracer: with `tracer = no` no Probe is registered and the agent logs one line.
- The minimum time of a trace is `tracer.min.trace.time` (an operation inside another trace is part of it anyway). No data options and no obsolete keys.
- The Hot Rod client writes keys and values into the messages of its exceptions, so the tracer leaves out the messages of the exceptions of `org.infinispan.client.hotrod` and of the client's own `java.net.SocketTimeoutException`, also with `infinispan.instrument = no`. Class names and stack traces stay.

## Libraries and Boot lines

- Library Infinispan Hot Rod client (`org.infinispan:infinispan-client-hotrod`, or `infinispan-client-hotrod-jakarta`), versions 14.0 to 16.3.
- Managed by every Boot line from 3.0 to 4.2; the e2e stack is the `infinispan` app of the `data-nosql` suite.

## Probes

- Probe `ISPN_OP`: hooks `get`, `getAll`, `put`, `putAll`, `putIfAbsent`, `replace`, `remove`, `containsKey`, `size`, `clear`, `getWithMetadata`, `replaceWithVersion`, `removeWithVersion`, `compute`, `computeIfAbsent`, `computeIfPresent` and `merge` of `org.infinispan.client.hotrod.impl.RemoteCacheSupport`; records a `db` Span and the metric. A call that other hooked calls make (a sync method that waits for its async form, a delegating cache) is counted once.
- Probe `ISPN_ASYNC`: hooks `getAsync`, `putAsync`, `putIfAbsentAsync`, `replaceAsync`, `removeAsync`, `containsKeyAsync`, `getWithMetadataAsync`, `removeWithVersionAsync` and `replaceWithVersionAsync` of `RemoteCacheSupport`, `RemoteCacheImpl`, `DelegatingRemoteCache` and `InvalidatedNearRemoteCache` (all in `org.infinispan.client.hotrod.impl`); remembers the operation and the cache for the duration of the call. It also hooks `computeAsync`, `computeIfAbsentAsync`, `computeIfPresentAsync`, `mergeAsync` and the lambdas of `RemoteCacheImpl` that run the second step of a conditional or compute operation, so that this step is not counted again.
- Probe `ISPN_BEGIN_14` (Hot Rod 14.0 to 15.0, and the `-legacy` artifact of 15.2): hooks the constructors of `org.infinispan.client.hotrod.impl.operations.HotRodOperation`; begins the Async Span of the async call that creates this operation, as a child of the current Span (a Root Span when there is none).
- Probe `ISPN_DONE_14` (the same versions): hooks `HotRodOperation#complete` and `#completeExceptionally`; ends the Async Span and records the metric.
- Probe `ISPN_BEGIN_15` (Hot Rod 15.2 and later): hooks `org.infinispan.client.hotrod.impl.transport.netty.OperationDispatcher#execute` and `#executeOnSingleAddress`; begins the Async Span as `ISPN_BEGIN_14` does.
- Probe `ISPN_DONE_15` (Hot Rod 15.2 and later): hooks `OperationDispatcher#handleResponse`; ends the Async Span and records the metric when the operation is done. A failed send that the client repeats ends nothing.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `infinispan`). Names are described in `install/common/names.md`.
- Attribute `db.operation.name`: the method as the application called it, for example `get`, `put` or `getAsync`.
- Attribute `db.collection.name`: the name of the cache.
- Attribute `error.type` on a failed operation: the class name of the exception.
- No `server.address` and no `db.namespace`: a client talks to a cluster.

## Metrics

- Metric `db.client.operation.duration` (seconds, per operation; shared with JDBC, LDAP and the other data stores): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`infinispan`), `db_operation_name`, `db_collection_name` (the cache name) and `error_type` for failed operations.
- Zabbix keys `db.client.calls[infinispan,,{operation},{cache}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, the totals `db.client.calls[infinispan]` and `db.client.errors[infinispan]`, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; missing trailing arguments mean any. `db.client.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client`, shared by every database Module.

## Limits

- Not covered: embedded Infinispan caches; only the Hot Rod client is hooked.
- The bulk and multi-operation async methods `putAllAsync`, `getAllAsync`, `sizeAsync`, `clearAsync`, `removeAllAsync`, `computeAsync`, `computeIfAbsentAsync`, `computeIfPresentAsync` and `mergeAsync` are not recorded: they run several network operations.
- The Span of `replaceAsync(key, oldValue, newValue)` and `removeAsync(key, value)` covers their first network operation only, the versioned read.
- A `getAsync` that the near cache answers sends nothing and has no Span.
- A client-side timeout of the Hot Rod client ends the Span as an error (on an Async Span with `error.type` `java.net.SocketTimeoutException`). A future that the application cancels or completes itself keeps its Span open until the answer or the client's timeout.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
