---
layout: docs
title: "Probe Group jdbc"
short: "jdbc"
comment: "SQL through any JDBC driver and connection pool"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 42
---

The Probe Group `jdbc` (Module `jdbc`) traces and counts SQL calls of any JDBC driver behind any connection pool: one
`db` Span and one call of the metric `db.client.operation.duration` per statement execution, batch, commit and rollback.
The Probes hook the interfaces of `java.sql` and `javax.sql`, not the classes of single drivers, except for a few classes
of sqlite-jdbc (see Probes below). The Module is created by its Module Triggers when classes of `java.sql`, `javax.sql`,
a driver or a pool are loaded, or listed in `modules`, for example `modules = init, jdbc`.

All execution Probes share the re-entry guard `jdbc`: the outermost call on a thread, usually on the pool's proxy,
opens the Span and records the metric; the driver's calls inside it are not counted again, nor are statements a driver
runs inside `commit` or `executeBatch`.

## Key and default

- Key `jdbc.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jdbc.instrument = no` no JDBC Probe is registered and the metric of the group is not exported.
- Tracing follows `tracer`; the minimum time of a trace is `tracer.min.trace.time` (a call inside another trace is part of it anyway).
- Obsolete Module ids, each an alias of `jdbc` with one warning: `sql`, `jdbc/db2`, `jdbc/h2`, `jdbc/jtds`, `jdbc/mssql`, `jdbc/mysql`, `jdbc/oracle`, `jdbc/pgsql`, `jdbc/wasjdbc`.
- Obsolete keys, ignored with one warning each: `sql.stats` and `sql.trace` (use `jdbc.instrument`), `sql.stats.mbean` (the metrics are `db.client.*`), `sql.trace.time` (`tracer.min.trace.time` applies).
- Kept keys: `sql.tags` (default no) also counts every Span in the metric `zorka.tag.duration` by a tag of its SQL; `sql.tags.1.sql`, `sql.tags.2.sql`, … are regular expressions and `sql.tags.1`, `sql.tags.2`, … their tags (the last match wins), `sql.tags.0` is the tag of the rest (default `OTHER`; commits, rollbacks and calls of unknown SQL have it too).
- Kept key `sql.params` (default no): with `yes`, the Span of an execution carries the bind values of its statement as `db.query.parameter.<key>`. It needs tracing. Values are not masked: they can hold personal data and secrets, which the Spans in the collector then hold too. The key applies to CQL, SQL++ and Cypher too, see [cassandra](cassandra.md), [couchbase](couchbase.md) and [neo4j](neo4j.md).

## Libraries and Boot lines

- Any JDBC driver and any pool that implements the `java.sql` and `javax.sql` interfaces, on JDK 8 to 25; these packages have no `jakarta` twin.
- Drivers, Boot lines 3.0 to 4.2 (managed, Probe Coverage Check): PostgreSQL 42.5.4 to 42.7.15, MySQL Connector/J 8.0.33 to 26.10.0, MariaDB 3.1.4 to 3.5.11, Oracle (`ojdbc11`) 21.7 to 23.26, Microsoft SQL Server 11.2.3 to 13.6.3, Firebird (Jaybird) 4.0.9 to 6.0.7, SQLite 3.39 to 3.53, H2 2.1.214 to 2.5.252, DB2 (`jcc`) 11.5.9 to 12.1.5, jTDS 1.3.1, Derby 10.16.1.1 and HSQLDB 2.7.2 to 2.7.3.
- Pools, Boot lines 3.0 to 4.2 (managed, Probe Coverage Check): HikariCP 5.0.1 to 7.1.0, Commons DBCP 2 2.9 to 2.14, Tomcat JDBC 10.1 and 11.0 and Oracle UCP 21.7 to 23.26.
- Vibur DBCP, version 26.0: from Boot 3.5 (Boot lines 3.5 to 4.2, Probe Coverage Check).

## Probes

- Probe `JDBC_EXEC_SQL`: hooks `java.sql.Statement#execute`, `#executeQuery`, `#executeUpdate` and `#executeLargeUpdate` with the SQL as first argument; records the Span and the metric.
- Probe `JDBC_EXEC`: hooks the same methods without arguments (prepared and callable statements); records the Span and the metric, with the SQL the statement was prepared with.
- Probe `JDBC_EXEC_BATCH`: hooks `java.sql.Statement#executeBatch` and `#executeLargeBatch`; records one Span and one call for the whole batch.
- Probe `JDBC_TX`: hooks `java.sql.Connection#commit()` and `#rollback()`; records the Span and the metric. `rollback(Savepoint)` does not end a transaction and is not recorded.
- Probe `JDBC_ADD_BATCH`: hooks `java.sql.Statement#addBatch()`; counts the statements of a batch.
- Probe `JDBC_ADD_BATCH_SQL`: hooks `java.sql.Statement#addBatch(String)`; counts them and remembers up to 16 distinct texts.
- Probe `JDBC_CLEAR_BATCH`: hooks `java.sql.Statement#clearBatch`; forgets the batch.
- Probe `JDBC_PREPARE`: hooks `java.sql.Connection#prepareStatement` and `#prepareCall`; remembers the SQL and the connection of the returned statement.
- Probe `JDBC_CREATE_STMT`: hooks `java.sql.Connection#createStatement`; remembers the connection of the returned statement.
- Probe `JDBC_CONNECT`: hooks `java.sql.Driver#connect`; remembers the database of the returned connection, parsed from the URL.
- Probe `JDBC_DS_CONNECT`: hooks `javax.sql.DataSource#getConnection` (and `org.apache.tomcat.jdbc.pool.DataSourceProxy#getConnection`); remembers the database of the returned connection: that of the driver's connection opened inside, else that of the JDBC URL the data source has.
- Probe `JDBC_PARAM_SET` (only with `sql.params = yes`): hooks `setString`, `setNString`, `setInt`, `setLong`, `setShort`, `setByte`, `setBoolean`, `setDouble`, `setFloat`, `setBigDecimal`, `setDate`, `setTime`, `setTimestamp` and `setObject`, each with a parameter and a value, of `java.sql.PreparedStatement` (by index) and `java.sql.CallableStatement` (by name); remembers the value.
- Probe `JDBC_PARAM_NULL` (only with `sql.params = yes`): hooks `setNull(parameter, sqlType)` of both interfaces; remembers a null.
- Probe `JDBC_PARAM_CLEAR` (only with `sql.params = yes`): hooks `java.sql.PreparedStatement#clearParameters` and `#addBatch()`; forgets the values.
- Class `org.sqlite.jdbc3.JDBC3Statement` of sqlite-jdbc declares the `execute` methods with SQL, `executeBatch`, `addBatch(String)` and `clearBatch` but implements no `java.sql` interface, so `JDBC_EXEC_SQL`, `JDBC_EXEC_BATCH`, `JDBC_ADD_BATCH_SQL` and `JDBC_CLEAR_BATCH` hook it by name too.
- Class `org.sqlite.jdbc3.JDBC3PreparedStatement` of sqlite-jdbc declares the setters (all but `setNString`), `setNull`, `clearParameters` and `addBatch()` but does not implement `java.sql.PreparedStatement`, so `JDBC_PARAM_SET`, `JDBC_PARAM_NULL` and `JDBC_PARAM_CLEAR` hook it by name too.
- Probe `JDBC_SQLITE_SETUP`: hooks `org.sqlite.SQLiteConfig#apply` of sqlite-jdbc, which sets a new connection up with `PRAGMA` statements, the key of an encrypted database among them; the statements inside have no Span, no metric and their text is not recorded.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (from the JDBC URL, for example `postgresql`, `mysql`, `oracle.db`, `microsoft.sql_server`, `h2database`; `other_sql` when it is not known). Names are described in `install/common/names.md`.
- Attributes `server.address`, `server.port` and `db.namespace`: host, port (when the URL has one) and database name, SID, service or file name without directory and extension (H2: with the path), parsed from the JDBC URL. The URL itself, user names, passwords and other connection properties are never recorded.
- Attribute `db.query.text`: the SQL as executed, with its `?` placeholders; for a batch of texts, the distinct ones joined by `; `. Values that are written into the text by the application are part of it.
- Attributes `db.query.parameter.<key>` (only with `sql.params = yes`): one per bound value, `<key>` the 0-based index of the parameter (`setString(1, …)` is `db.query.parameter.0`) or the name given to a `CallableStatement`. At most 32 values per statement, each cut to 256 characters. Strings, numbers, booleans, characters, dates and `java.time` values are recorded as their text, a null as `null`, any other object as its class name in brackets (its `toString()` is not called). Values stay with the statement until they are changed or `clearParameters()` is called; `addBatch()` forgets them, so Spans of batches, commits and rollbacks carry none.
- Attribute `db.operation.name`: the first keyword of the SQL (`SELECT`, `INSERT`, `CALL`, …), `COMMIT`, `ROLLBACK`, `BATCH INSERT` for a batch of one operation, `BATCH` for a mixed one, `other` when it is not known.
- Attribute `db.operation.batch.size`: the number of statements of a batch of two or more; a smaller batch is recorded as a plain execution.
- Attribute `db.response.affected_rows`: the update count returned by `executeUpdate` and `executeLargeUpdate`, or the sum of the known counts a batch returned.
- Attributes `error.type` (class name of the exception) and `db.response.status_code` (the SQL state of a `java.sql.SQLException`) on a failed call.

## Logical operations

- A frame is one operation of an upper layer on a thread, such as a template call or a mapper statement: a Probe opens it with attributes and closes it when the operation returns or fails.
- Every `db` Span run while a frame is open carries its attributes, commits and rollbacks included.
- Frames are filled by the Probe Groups `spring.jdbc`, `mybatis`, `jpa` and `spring.data`; their attributes are described with those groups.
- Frames nest: the inner frame wins on an attribute name that two frames have.
- At most 16 frames of a thread are stored; a deeper one adds nothing.
- A frame holds for its own thread only: nothing is carried to other threads or into reactive pipelines.
- The attributes are on Spans only, never metric labels.
- With `jdbc.instrument = no` or with tracing off there are no frames.

## Metrics

- Metric `db.client.operation.duration` (seconds, per operation; shared with LDAP and the data stores): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name`, `db_namespace` (absent when longer than 64 characters), `db_operation_name`, `server_address` and `error_type` for failed calls; `db_collection_name` is not set for SQL.
- Its Zabbix keys: `db.client.calls[{system},{namespace},{operation},,{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; missing trailing arguments mean any, for example `db.client.calls[postgresql,shop]`. `db.client.threads` is not measured for this group and reads 0.
- Metric `zorka.tag.duration` (only with `sql.tags = yes`): labels `zorka_tag_group` (`sql`) and `zorka_tag`; Zabbix keys `zorka.tag.calls[sql,{tag}]` and the other `zorka.tag.*` keys. `zorka.tag.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client` (calls, errors and times per system, namespace, operation, collection and server), shared by every database Module, of the family `db.client.returned_rows` (Probe Group [jdbc.rows](jdbc.rows.md)) and of the pool families `db.client.connection*` (Probe Group [jdbc.pool](jdbc.pool.md)).

## Limits

- Not covered: connecting, preparing, closing and savepoints have no Span of their own; connection pools are monitored by the Probe Group [jdbc.pool](jdbc.pool.md). Rows read by queries are counted by the Optional Probe Group [jdbc.rows](jdbc.rows.md) only.
- With `sql.params = yes`, these setters have no Probe of their own: `setBytes`, those of streams, readers, `Blob`, `Clob`, `Array`, `Ref`, `URL`, `RowId` and `SQLXML`, `setObject` with an SQL type, `setNull` with a type name and the `Calendar` forms. Behind a pool that hands out statements of its own, whether wrapper classes (HikariCP) or run-time proxies (Tomcat JDBC by default, Vibur DBCP), their values are not recorded, and a parameter bound again in such a form keeps the value recorded before.
- Without a pool, or with a pool that hands out the driver's own statements, the value of such a setter is recorded where the driver binds it through one of the hooked setters. PostgreSQL JDBC and sqlite-jdbc do so for a reader with a length (`setCharacterStream(parameter, reader, length)`): its text is recorded, cut to 256 characters. What is recorded is the value the driver passes on, for example the id of the large object for a `Clob` in PostgreSQL. Where the driver binds in another way, the parameter keeps the value recorded before.
- The values of the single entries of a batch are not recorded.
- A pool rolls back a connection that is returned with an open transaction (HikariCP does): that `ROLLBACK` is recorded as any other. So is a statement that a driver or a pool runs by itself outside another call, such as a validity check or connection setup; the setup statements of sqlite-jdbc are left out, see `JDBC_SQLITE_SETUP`.
- The WebSphere adapter is matched like any pool; the JNDI name of its data source is no longer recorded.
- A pool whose connections are run-time proxies and that has no readable JDBC URL gets its database from the first statement on; an earlier commit has `other_sql`.
- A statement created before the Module has no SQL text when it is executed without arguments, and the agent never asks the statement for it (its text may hold parameter values).
- At most 100,000 live connections, statements and data sources each are remembered; calls on those beyond it are recorded without their database or prepared SQL.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
