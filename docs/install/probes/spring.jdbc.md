---
layout: docs
title: "Probe Group spring.jdbc"
short: "spring.jdbc"
comment: "Spring JdbcTemplate, NamedParameterJdbcTemplate and JdbcClient operations on JDBC Spans"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 84
---

The Probe Group `spring.jdbc` (Module `db/springjdbc`) names, on every JDBC `db` Span, the Spring JDBC operation that
ran it: `JdbcTemplate.queryForObject`, `NamedParameterJdbcTemplate.update`, `JdbcClient.list`. It creates no Span and no
metric.

The Module is created by its Module Trigger `org.springframework.jdbc`, or listed in `modules`, for example
`modules = init, db/springjdbc`. It creates the Module `jdbc`, whose `db` Spans it annotates.

## Key and default

- Key `spring.jdbc.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `spring.jdbc.instrument = no` no Probe of the group is registered. No data options and no obsolete keys.
- The attribute needs `tracer = yes` and group `jdbc`; with the tracer off no Probe is registered.

## Libraries and Boot lines

- Library Spring JDBC (`spring-jdbc`) 6.0 to 7.1, managed by every Boot line from 3.0 to 4.2.
- `JdbcClient` exists from Spring 6.1 (Boot 3.2), its batch operation from 7.1.

## Probes

- One Probe per API and method, `SPRING_JDBC_{API}_{METHOD}`, hooking the public method of that name in every implementation of the interface.
- Probes `SPRING_JDBC_TEMPLATE_*`: `batchUpdate`, `call`, `execute`, `query`, `queryForList`, `queryForMap`, `queryForObject`, `queryForRowSet`, `queryForStream` and `update` of `org.springframework.jdbc.core.JdbcOperations`; value prefix `JdbcTemplate`.
- Probes `SPRING_JDBC_NAMED_TEMPLATE_*`: the same methods without `call` of `org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations`; value prefix `NamedParameterJdbcTemplate`.
- Probes `SPRING_JDBC_CLIENT_*`: `query` and `update` of `JdbcClient.StatementSpec`, `listOfRows`, `rowSet`, `singleColumn` and `singleRow` of `JdbcClient.ResultQuerySpec`, `list` and `stream` of `JdbcClient.MappedQuerySpec`; value prefix `JdbcClient`.
- Probe `SPRING_JDBC_CLIENT_BATCH`: `update` of `JdbcClient.BatchSpec`; value `JdbcClient.batch`.
- Only the outermost operation of a thread counts: a `NamedParameterJdbcTemplate` or `JdbcClient` call that runs through `JdbcTemplate` keeps its own name.

## Trace Types and attributes

- No Trace Type: the group adds an attribute to the Spans of `jdbc`.
- `spring.jdbc.operation`: the class and method of the operation, such as `JdbcTemplate.batchUpdate`, on every JDBC Span run inside it; absent on statements run outside one.
- The name is described in `install/common/names.md`.

## Metrics

- None: the calls are counted and timed by `jdbc` (`db.client.operation.duration`).

## Template

- None.

## Limits

- Default methods of `JdbcClient` are recorded as the method they call: `single()`, `optional()` and `set()` as `JdbcClient.list`, `singleValue()` and `optionalValue()` as `JdbcClient.singleColumn`.
- JDBC run inside a callback of an operation (a `RowCallbackHandler`, a `ResultSetExtractor`, a `ConnectionCallback`) carries the outer operation.
- `SimpleJdbcInsert`, `SimpleJdbcCall`, `StoredProcedure` and `JdbcAggregateTemplate` have no names of their own: their statements carry the template operation they delegate to.
- R2DBC is not covered.
