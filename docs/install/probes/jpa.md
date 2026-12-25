---
layout: docs
title: "Probe Group jpa"
short: "jpa"
comment: "JPA EntityManager, Hibernate sessions and flushes, lock failures"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 44
---

The Probe Group `jpa` (Module `db/jpa`) shows what JPA does between an application and its JDBC statements: the
`EntityManager` operation that ran a statement, how many statements, flushes and entities a Hibernate session had (the
usual sign of an N+1 query), how long flushes take and how often a lock fails. It enables no Hibernate `Statistics` and
registers no listener or interceptor.

The Module is created by its Module Triggers `jakarta.persistence`, `javax.persistence` and `org.hibernate`, or listed in
`modules`, for example `modules = init, db/jpa`. It creates the Module `jdbc`, whose `db` Spans it annotates.

## Key and default

- Key `jpa.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jpa.instrument = no` no Probe of the group is registered and its metrics are not exported. No data options and no obsolete keys.
- The metrics need no tracer; the Span attributes need `tracer = yes`. `jpa.operation` also needs group `jdbc`.

## Libraries and Boot lines

- Library JPA API 2.2 (`javax.persistence`), 3.1 and 3.2 (`jakarta.persistence`): the `EntityManager` operations and the lock failures, with any provider.
- Library Hibernate ORM 6.1 to 7.4 (`hibernate-core`), managed by every Boot line from 3.0 to 4.2: the session counts and the flush metric.

## Probes

- Probes `JPA_EM_FIND`, `JPA_EM_GET_REFERENCE`, `JPA_EM_PERSIST`, `JPA_EM_MERGE`, `JPA_EM_REMOVE`, `JPA_EM_REFRESH`, `JPA_EM_LOCK`, `JPA_EM_FLUSH`: hook the method of that name in every implementation of `javax.persistence.EntityManager` and `jakarta.persistence.EntityManager`; name the operation on the JDBC Spans run inside it. An operation run inside another one (a proxy that delegates, a `persist` of a `merge`) is part of the outer one.
- Probes `JPA_LOCK_OPTIMISTIC`, `JPA_LOCK_PESSIMISTIC`, `JPA_LOCK_TIMEOUT`: hook the constructors of `OptimisticLockException`, `PessimisticLockException` and `LockTimeoutException` under `javax.persistence` and `jakarta.persistence`; count a failure. Exceptions built over the same cause object count once (Hibernate 6 converts the failure of a commit twice).
- Probe `HIBERNATE_STATEMENT`: hooks `jdbcExecuteStatementStart` and `jdbcExecuteBatchStart` of `org.hibernate.engine.spi.SessionEventListenerManager`; counts a statement of the session.
- Probe `HIBERNATE_FLUSH_END`: hooks `flushEnd(int, int)` of the same interface; counts a flush of the session.
- Probe `HIBERNATE_FLUSH`: hooks `org.hibernate.event.internal.DefaultFlushEventListener#onFlush`; times the flush.
- Probe `HIBERNATE_SESSION_CLOSE`: hooks `org.hibernate.internal.AbstractSharedSessionContract#close()`; puts the counts of the session on the current Span.

## Trace Types and attributes

- No Trace Type: the group adds attributes to the Spans of others.
- `jpa.operation`: `find`, `getReference`, `persist`, `merge`, `remove`, `refresh`, `lock` or `flush`, on the JDBC Spans the operation ran.
- `hibernate.session.statements`: executed statements and JDBC batches of the session.
- `hibernate.session.flushes`: flushes that had work.
- `hibernate.session.entities`: entities the session manages when it closes (0 for a `StatelessSession`).
- The three session attributes are set when the session closes, on the Span that is current on the closing thread, when the session executed a statement or manages an entity. With Spring Boot's default open-in-view the session of a request closes inside the request's server Span, so they are the counts of the request.
- Names are described in `install/common/names.md`.

## Metrics

- Metric `hibernate.flush.duration` (a call metric, seconds, with `error.type`), label `jpa.persistence_unit.name` (the session factory's name, else its `hibernate.persistenceUnitName` property; absent without both): Prometheus `hibernate_flush_duration_seconds_count` and `hibernate_flush_duration_seconds_sum`; Zabbix keys `hibernate.flush.calls[{#NAME}]`, `hibernate.flush.errors`, `hibernate.flush.time`, `hibernate.flush.max`, `hibernate.flush.avg1`, `hibernate.flush.avg5`, `hibernate.flush.avg15` and `hibernate.flush.threads` with the same arguments, and `hibernate.flush.discovery`. `hibernate.flush.threads` is not measured for this group and reads 0.
- Metric `jpa.lock.failures` (failures, a counter), label `jpa.lock.failure_kind` (`optimistic`, `pessimistic`, `timeout`): Prometheus `jpa_lock_failures_total`; Zabbix keys `jpa.lock.failures.count[{#FAILURE_KIND}]` and `jpa.lock.failures.discovery`.

## Template

- File `templates/zabbix7/zorka_jpa.yaml`; templates `Zorka jpa` and `Zorka jpa active`; the `hibernate.flush.*[]` items and `jpa.lock.failures.count[]` with the totals, and discovery `hibernate.flush.discovery[]` and `jpa.lock.failures.discovery[]` with item prototypes.

## Limits

- The counts are per session and written when it closes: a session that is never closed writes nothing, and one that closes outside a Span leaves them nowhere. When several sessions with work close in one Span, the values of the last one stay.
- Auto-flushes (the partial flushes before a query) are neither counted nor timed.
- Lock failures have no persistence unit label: no session is known where the exception is built.
- Hibernate `Statistics` is never enabled: there are no entity, query or second-level cache metrics.
- The Hibernate Probes are tested on Hibernate 6.1 to 7.4 only. On Hibernate 5 their hooks partly match, without a guarantee: early 5.x and older versions have no session counts.
