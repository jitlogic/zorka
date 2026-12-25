---
layout: docs
title: "Probe Group mybatis"
short: "mybatis"
comment: "MyBatis statement ids on JDBC Spans and per-statement metrics"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 57
---

The Probe Group `mybatis` (Module `db/mybatis`) tells which MyBatis mapped statement runs: the JDBC `db` Spans of a
statement carry its id, and every mapper call is measured in a call metric per statement id. No MyBatis plugin
(`Interceptor`) is registered, no Span of its own is opened, and neither SQL texts nor parameters are read.

The Module is created by its Module Trigger `org.apache.ibatis`, or listed in `modules`, for example
`modules = init, db/mybatis`. It creates `jdbc`.

## Key and default

- Key `mybatis.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `mybatis.instrument = no` no Probe of the group is registered and its metric is not exported. No data options and no obsolete keys.
- The metric needs no tracer; the attribute needs `tracer = yes` and the group `jdbc` enabled.

## Libraries and Boot lines

- Library MyBatis 3.5.x (`org.mybatis:mybatis`), `javax` and `jakarta` applications alike.
- With Spring Boot: `mybatis-spring-boot-starter` 3.0.x (Boot 3.0 to 3.5) and 4.x (Boot 4.0 to 4.2), paired with the version table.
- MyBatis without Spring, and APIs built on it (MyBatis Dynamic SQL, MyBatis-Plus), are seen as far as they call the `Executor`.

## Probes

- Probe `MYBATIS_EXECUTOR`: hooks `query` (four and six arguments), `queryCursor` and `update` of every implementation of `org.apache.ibatis.executor.Executor`; records the id of the `MappedStatement` and the duration of the call. The outermost `Executor` call of a thread counts alone, so one mapper call is one record, however many executors it passes (plugins, the second level cache).

## Trace Types and attributes

- No Trace Type: the statements are the `db` Spans of the `jdbc` group.
- `mybatis.statement.id`: the id of the mapped statement, `<mapper interface>.<method>` (for XML `<namespace>.<id>`), on every JDBC `db` Span executed during the call.
- Names are described in `install/common/names.md`.

## Metrics

The label is bounded by the statements that the mappers declare, and `metrics.series.max` caps the series.

- Metric `mybatis.statement.duration` (a call metric, unit `s`), label `mybatis.statement.id`: the time of the `Executor` call, with the mapping of the result and also when the result comes from a MyBatis cache; a failed call has `error.type`, the class of the exception as the executor threw it. Prometheus `mybatis_statement_duration_seconds` (`_count`, `_sum`) with label `mybatis_statement_id`; Zabbix keys `mybatis.statement.calls[{#ID}]`, `mybatis.statement.errors`, `mybatis.statement.time`, `mybatis.statement.max`, `mybatis.statement.avg1`, `mybatis.statement.avg5`, `mybatis.statement.avg15` and `mybatis.statement.threads` with the same arguments, and `mybatis.statement.discovery`. `mybatis.statement.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_mybatis.yaml`; templates `Zorka mybatis` and `Zorka mybatis active`; the items `mybatis.statement.*[]` with the totals of all statements, and discovery `mybatis.statement.discovery[]` with item prototypes per statement id.

## Limits

- `BatchExecutor` only adds to a JDBC batch in the statement call. Batches flushed by `flushStatements` or commit run outside it, and their Spans carry no statement id. Batches flushed by a following `query` or `queryCursor` of the same session carry that query's id and count in its time and errors.
- The label is bounded by the mapped statements of the application: statements generated at run time under new ids each add a series, up to `metrics.series.max`.
- A statement run inside another one (`selectKey`, except after a batch flushed by `flushStatements` or commit, where it is a call of its own; an eager nested select) carries the id of the outer one and is not counted apart. A lazily loaded nested select is a call of its own.
- The time of `queryCursor` leaves out the fetching of the rows.
