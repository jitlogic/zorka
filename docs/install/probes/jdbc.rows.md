---
layout: docs
title: "Probe Group jdbc.rows"
short: "jdbc.rows"
comment: "rows read from JDBC result sets, per fetch and as a counter"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 43
---

The Optional Probe Group `jdbc.rows` (Module `jdbc`) counts the rows the application reads from each result set of a
query: one fetch `db` Span per result set, a child of the execution's Span (with `getResultSet()`, of the Span around
it), and the counter `db.client.response.returned_rows`. It adds to the Probe Group [jdbc](jdbc.md), whose statement
data it uses.

## Key and default

- Key `jdbc.rows.instrument`, default false; optional: yes, so `instrument.optional` applies: yes. `instrument.optional = yes` turns the group on unless `jdbc.rows.instrument = no` is set. The group has no options.
- With `jdbc.instrument = no` it registers nothing, even when switched on.
- While it is off, no method of a result set is instrumented.
- Cost when on: every outermost `ResultSet.next()` call runs a Probe: two submissions (ENTER and RETURN), which allocate a record and a lookup key, one lookup and one increment; and every result set has one Async Span. Enable it when you need to know how many rows queries return to the application, for example to find queries that read far more than they show; leave it off where result sets are large and the numbers are not used.

## Libraries and Boot lines

- Any JDBC driver and any pool that implements the `java.sql` interfaces, on JDK 8 to 25; these packages have no `jakarta` twin.
- Boot lines 3.0 to 4.2: the hooks are matched in PostgreSQL JDBC, H2 and SQLite on every managed and paired version (Probe Coverage Check).
- Behind a pool that wraps result sets (HikariCP does), the result set counted is the pool's, the one the application holds.

## Probes

- Probe `JDBC_ROWS_OPEN`: hooks `java.sql.Statement#getResultSet`; starts the fetch of the result set it returns, when the statement's own execution has returned before.
- Probe `JDBC_ROWS_NEXT`: hooks `java.sql.ResultSet#next`; counts a row when it returns true, ends the fetch when it returns false.
- Probe `JDBC_ROWS_CLOSE`: hooks `java.sql.ResultSet#close`; ends the fetch of a result set that was not read to its end.
- The execution Probes of `jdbc` start the fetch of a result set that an execution returns (`executeQuery`).
- sqlite-jdbc declares `next` and `getResultSet` in classes that implement no `java.sql` interface, so `JDBC_ROWS_NEXT` hooks `org.sqlite.jdbc3.JDBC3ResultSet#next` and `JDBC_ROWS_OPEN` hooks `org.sqlite.jdbc3.JDBC3Statement#getResultSet` by name too.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name`. The fetch is an Async Span: it starts when the result set is returned and ends at the last `next()` or at `close()`. So it can end after its parent.
- Attributes `db.system.name`, `db.namespace`, `server.address` and `db.query.text` of the statement (as on its execution Span, see [jdbc](jdbc.md)), and `db.response.returned_rows`, the number of rows read. Names are described in `install/common/names.md`.

## Metrics

- Metric `db.client.response.returned_rows`, a counter (a sum of rows; there is no histogram of rows per query): Prometheus `db_client_response_returned_rows_total` with labels `db_system_name` and `db_namespace` (absent when longer than 64 characters).
- Zabbix keys `db.client.returned_rows.count[{system},{namespace}]` and `db.client.returned_rows.discovery[]`, LLD macros `{#NAME}` (the database system) and `{#NAMESPACE}`; missing trailing arguments mean any.
- Rows are added when the fetch ends, also with `tracer = no`, which leaves out the Spans only.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; the items and discovery of the family `db.client.returned_rows` count the rows per database system and namespace.

## Limits

- Only rows read by `next()` count: not those reached by `absolute`, `relative`, `previous`, `first` or `last`. There is no time to the first row and no Span per row.
- A result set that is neither read to its end nor closed gives no Span and no rows: it is dropped after `tracer.async.timeout`, or when it is garbage collected. Closing its statement or connection ends it only if that calls `close()` on the result set itself (without a pool, closing a statement of sqlite-jdbc does).
- Result sets of `getGeneratedKeys` and OUT cursors of a `CallableStatement` are not counted, except the `getGeneratedKeys` result sets of sqlite-jdbc 3.39 to 3.42 without a pool, which that driver reads by an `executeQuery` of its own (3.43 does not support the call; 3.45 and later read the keys inside the execution, and without keys run an empty query of their own, which gives a fetch of 0 rows). Those of `DatabaseMetaData` are counted only without a pool that wraps result sets (HikariCP wraps them), and there only where the driver gets them by an ordinary `executeQuery` of its own.
- A driver that returns the same result set object for the next execution while the earlier one was not ended continues its count.
- `getResultSet()` called again after the rows were read starts another fetch, with no rows.
- At most 100,000 open result sets are remembered; rows of those beyond it are not counted.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
