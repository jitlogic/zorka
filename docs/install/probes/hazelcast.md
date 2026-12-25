---
layout: docs
title: "Probe Group hazelcast"
short: "hazelcast"
comment: "Hazelcast client map operations"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 30
---

The Probe Group `hazelcast` (Module `db/hazelcast`) traces and counts the operations of a Hazelcast client on its maps
(`IMap`): one `db` Span and one call of the metric `db.client.operation.duration` per operation. Sync methods are a
Span of the calling thread; single-key async methods are an Async Span that ends when the answer arrives. Keys and
values are never recorded.

The Module is created by its Module Trigger `com.hazelcast.client`, or listed in `modules`, for example
`modules = init, db/hazelcast`.

## Key and default

- Key `hazelcast.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `hazelcast.instrument = no` no Hazelcast Probe is registered and the metric of the group is not exported.
- The group needs the tracer: with `tracer = no` no Probe is registered and the agent logs one line.
- The minimum time of a trace is `tracer.min.trace.time` (an operation inside another trace is part of it anyway). No data options and no obsolete keys.

## Libraries and Boot lines

- Library Hazelcast (`com.hazelcast:hazelcast`), the client of versions 5.1.7 to 5.7.0; it has no `jakarta` twin.
- Managed by every Boot line from 3.0 to 4.2; the e2e stack is the `hazelcast` app of the `data-nosql` suite.

## Probes

- Probe `HZ_OP`: hooks `get`, `getAll`, `put`, `putAll`, `set`, `remove`, `delete`, `containsKey`, `putIfAbsent`, `replace`, `tryPut`, `putTransient`, `evict`, `evictAll`, `clear`, `size`, `keySet`, `values`, `entrySet`, `executeOnKey`, `executeOnKeys` and `executeOnEntries` of `com.hazelcast.client.impl.proxy.ClientMapProxy` and `com.hazelcast.client.map.impl.nearcache.NearCachedClientMapProxy`; records a `db` Span and the metric. A call that other hooked calls make (an overload chain, the near cache) is counted once.
- Probe `HZ_ASYNC`: hooks `getAsync`, `putAsync`, `setAsync`, `removeAsync`, `deleteAsync` (Hazelcast 5.4.0 and later) and `submitToKey` of the same classes; remembers the operation and the map for the duration of the call.
- Probe `HZ_INVOKE`: hooks `com.hazelcast.client.impl.spi.impl.ClientInvocation#invoke` and `#invokeUrgent`; begins the Async Span of the async call that sends this invocation, as a child of the current Span (a Root Span when there is none).
- Probe `HZ_DONE`: hooks `com.hazelcast.client.impl.spi.impl.ClientInvocation#complete` and `#completeExceptionally`; ends the Async Span and records the metric.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `hazelcast`). Names are described in `install/common/names.md`.
- Attribute `db.operation.name`: the method as the application called it, for example `get`, `set` or `getAsync`.
- Attribute `db.collection.name`: the name of the map.
- Attribute `error.type` on a failed operation: the class name of the exception.
- No `server.address` and no `db.namespace`: a client talks to a cluster.

## Metrics

- Metric `db.client.operation.duration` (seconds, per operation; shared with JDBC, LDAP and the other data stores): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`hazelcast`), `db_operation_name`, `db_collection_name` (the map name) and `error_type` for failed operations.
- Zabbix keys `db.client.calls[hazelcast,,{operation},{map}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, the totals `db.client.calls[hazelcast]` and `db.client.errors[hazelcast]`, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; missing trailing arguments mean any. `db.client.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client`, shared by every database Module.

## Limits

- Not covered: embedded Hazelcast members; only the classes of the client are hooked.
- The bulk and multi-operation async methods `putAllAsync`, `setAllAsync` and `submitToKeys` are not recorded: they run several network operations.
- `compute`, `computeIfAbsent`, `computeIfPresent` and `merge` are not recorded.
- A `getAsync` that the near cache answers sends nothing and has no Span.
- Data structures other than `IMap` (queues, topics, locks, `JCache`, SQL) are not covered.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
