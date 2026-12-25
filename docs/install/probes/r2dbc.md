---
layout: docs
title: "Probe Group r2dbc"
short: "r2dbc"
comment: "R2DBC statements (PostgreSQL, H2, MySQL, MariaDB, SQL Server, Oracle), Spring DatabaseClient, Spring Data R2DBC, r2dbc-pool"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 62
---

The Probe Group `r2dbc` (Module `db/r2dbc`) traces and counts the statements applications run through R2DBC, on the
drivers of PostgreSQL, H2, MySQL, MariaDB, SQL Server and Oracle: one `db` Span and one call of the metric `db.client.operation.duration` per
statement, for the plain R2DBC SPI, Spring's `DatabaseClient` and Spring Data R2DBC (`R2dbcEntityTemplate` and
repositories) alike. It also exports the connection counts of r2dbc-pool.

A PostgreSQL statement is sent when its result is subscribed to and ends on the driver's I/O thread, so its Span is an
Async Span. It begins when the driver queues the request on its connection and ends when the server is ready again, the
server or the connection reports an error, or the application cancels. A statement made through `DatabaseClient` belongs
to the trace of the request that called it, also when the pool hands it a connection on the thread of another request;
one made through the SPI alone belongs to the Span of the thread that subscribes.

The statements of MySQL, MariaDB, SQL Server and Oracle have Async Spans too. Each begins when the driver sends the request (Oracle: when it runs its JDBC statement) and ends with the response, with an error or with the cancel, as far as the driver lets them be told apart (§ Limits).

## Key and default

- Key `r2dbc.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `r2dbc.instrument = no` no Probe of the group is registered and none of its metrics is exported. The group has no options.
- The Module Triggers are `io.r2dbc`, `io.asyncer.r2dbc`, `org.mariadb.r2dbc`, `oracle.r2dbc` and `org.springframework.r2dbc`, so the Module is created when the application loads R2DBC (or list it in `modules`).
- Statements need the tracer: with `tracer = no` only the pool Probe is registered, one line is logged, and there is no `db.client.operation.duration` of R2DBC, because the duration is that of the Span.

## Libraries and Boot lines

- r2dbc-postgresql (`org.postgresql:r2dbc-postgresql`) 1.0.2 to 1.1.3; Boot lines 3.0 to 4.2 (managed).
- r2dbc-h2 (`io.r2dbc:r2dbc-h2`) 1.0 and 1.1; Boot lines 3.0 to 4.2 (managed).
- r2dbc-mysql (`io.asyncer:r2dbc-mysql`) 1.0.6 and 1.1.3 to 1.4.3; Boot lines 3.1 to 4.2 (managed).
- r2dbc-mariadb (`org.mariadb:r2dbc-mariadb`) 1.1.4 to 1.4.2; Boot lines 3.1 to 4.2 (managed).
- r2dbc-mssql (`io.r2dbc:r2dbc-mssql`) 1.0.2 to 1.0.7; Boot lines 3.1 to 4.2 (managed).
- oracle-r2dbc (`com.oracle.database.r2dbc:oracle-r2dbc`) 1.0.0 to 1.3.0; Boot lines 3.0 to 4.2 (managed).
- r2dbc-pool (`io.r2dbc:r2dbc-pool`) 1.0; Boot lines 3.0 to 4.2 (managed).
- Spring R2DBC (`org.springframework:spring-r2dbc`) 6.0 to 7.1 and Spring Data R2DBC (`org.springframework.data:spring-data-r2dbc`) 3.0 to 4.2; Boot lines 3.0 to 4.2 (managed).
- There is no `javax` or `jakarta` type in the hooks. The e2e stack `data-reactive` runs on every driver.

## Probes

- Probes `R2DBC_STATEMENT` and `R2DBC_BATCH`: hook `createStatement(String)` and `createBatch()` of every `io.r2dbc.spi.Connection`; note the SQL of a statement when the connection is one of these drivers.
- Probes `R2DBC_STATEMENT_ADD` and `R2DBC_BATCH_ADD`: hook `io.r2dbc.spi.Statement#add()` and `io.r2dbc.spi.Batch#add(String)`; count bindings and collect the SQL of a batch.
- Probe `R2DBC_EXECUTE`: hooks `execute()` of both; the driver objects made inside belong to this execution.
- Probes `R2DBC_CLIENT` and `R2DBC_CLIENT_APPLY`: hook the constructor and `apply(Connection)` of `org.springframework.r2dbc.core.ResultFunction`, which `DatabaseClient` makes on the caller's thread and applies when it has a connection; carry the caller's context to the statement.
- Probes `R2DBC_TEMPLATE`, `R2DBC_TEMPLATE_UPDATE` and `R2DBC_TEMPLATE_ENTITY`: hook the methods of `org.springframework.data.r2dbc.core.R2dbcEntityTemplate` that take a `Query` and an entity class, or an entity; name the entity. They add no Span.
- Probes `R2DBC_PG_FACTORY`, `R2DBC_PG_QUERY`, `R2DBC_PG_FLUX` and `R2DBC_PG_SUBSCRIBE`: hook `ExceptionFactory#withSql`, `ExtendedFlowDelegate#runQuery` and the constructor and `subscribe` of `util.FluxDiscardOnCancel` in `io.r2dbc.postgresql`; lead from an execution to the request the driver makes for it.
- Probe `R2DBC_PG_INTERNAL`: hooks `PostgresqlConnectionFactory#getIsolationLevel`, `codec.BuiltinDynamicCodecs#createQuery` and the look-ups of `codec.PostgresTypes`; statements the driver makes in them on a new connection get no Span.
- Probe `R2DBC_PG_BEGIN`: hooks the constructor of `io.r2dbc.postgresql.client.ReactorNettyClient$Conversation`, one request on a connection; begins the Span.
- Probes `R2DBC_PG_COMPLETE`, `R2DBC_PG_CANCEL`, `R2DBC_PG_ERROR`, `R2DBC_PG_ERROR_SEGMENT` and `R2DBC_PG_IO_ERROR`: hook `Conversation#complete`, `cancel` of the subscriber of `FluxDiscardOnCancel`, `ExceptionFactory#handleErrorResponse` and `#createException(ErrorDetails)`, and `Conversation#onError`; the first of them ends the Span and counts the statement.
- Probe `R2DBC_H2_CALL`: hooks `query` and `update` of `io.r2dbc.h2.client.SessionClient`, the synchronous calls of the driver; the Span is the call.
- Probe `R2DBC_H2_PREPARE`: hooks `SessionClient#createCommand`; when it throws (H2 reports syntax errors there) the statement is one Span with the error.
- Probes `R2DBC_MYSQL_*`: hook `client.ReactorNettyClient#exchange` (begin) and `#drainError`, the `dispose()` of the exchangeables, `client.RequestQueue#run`, `client.RequestTask#cancel0` and `#cancel(Throwable)`, `internal.util.DiscardOnCancelSubscriber#cancel` and `accept` of `BaseFluxExchangeable` and `PrepareExchangeable` (errors of the server) in `io.asyncer.r2dbc.mysql`.
- Probes `R2DBC_MARIADB_*`: hook `client.SimpleClient#sendCommand` and `#receive(DecoderState)`, and the constructors, `emit` and `onError` of `client.Exchange` in `org.mariadb.r2dbc`.
- Probes `R2DBC_MSSQL_*`: hook the `exchange` methods of `QueryMessageFlow` and `RpcQueryMessageFlow`, `util.FluxDiscardOnCancel` and its subscriber, `RpcQueryMessageFlow$OnCursorComplete#run` and `MssqlConnectionConfiguration#toConnectionOptions` (address) in `io.r2dbc.mssql`.
- Probes `R2DBC_ORACLE_*`: hook `OracleStatementImpl$JdbcStatement#execute` (begin), the constructor of `OracleResultImpl$ErrorResult` (error) and the methods of `OracleConnectionImpl` that run their own statements in `oracle.r2dbc.impl`, and `close()` of `oracle.jdbc.driver.OraclePreparedStatementWrapper` and `OracleCallableStatementWrapper` (end).
- Probe `R2DBC_POOL`: hooks the constructor of `io.r2dbc.pool.ConnectionPool`; tracks its gauges.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (`postgresql`, `h2database`, `mysql`, `mariadb`, `microsoft.sql_server` or `oracle.db`); `span.kind` `CLIENT` with `tracer.distributed = yes`; the agent attributes (`agent.attrs.*`, e.g. `local.service`). Names are described in `install/common/names.md`.
- Attribute `db.query.text`: the SQL with its parameter markers (`$1`, `?`, `:name`, `@name`) as the driver sends it, for PostgreSQL with the `RETURNING` clause of `returnGeneratedValues`; for a batch its statements joined with `; `. Bind values are never read. Values that the application writes into the text are part of it.
- Attribute `db.operation.name`: the first keyword of the SQL (`SELECT`, `INSERT`, …), `BATCH INSERT` for a batch of one operation, `BATCH` for a mixed one, `other` when it is not known.
- Attribute `db.operation.batch.size`: the number of statements of a `Batch`, or of bindings of a statement with more than one (PostgreSQL, MySQL, Oracle).
- Attribute `db.namespace`: the database of the connection (not MySQL and Oracle).
- Attributes `server.address` and `server.port`: the host the driver is configured with (PostgreSQL with one host, MariaDB without failover, SQL Server).
- Attribute `zorka.db.async.outcome` (not H2): `complete`; `cancel` when the application stopped before the end of the result, as `Flux.next()` and `take(n)` do; `error`.
- Attribute `error.type`: the SQLSTATE of a server error (SQL Server: the error number), also as `db.response.status_code`, else the class name of the exception, which is recorded with the Span.
- Attribute `spring.r2dbc.api`: `entity_template` or `database_client`; absent without Spring.
- Attribute `spring.data.entity.name`: the simple class name of the entity of an `R2dbcEntityTemplate` operation.

## Metrics

- Metric `db.client.operation.duration` (seconds, per statement; shared with the other database groups): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name`, `db_namespace` (absent when longer than 64 characters), `db_operation_name`, `server_address` (where the Span has it) and `error_type` for failed statements. A cancelled statement is counted, without an error.
- Its Zabbix keys: `db.client.calls[{system},{namespace},{operation},{collection},{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, and `db.client.discovery[]`; missing trailing arguments mean any, for example `db.client.calls[postgresql,shop]`. `db.client.threads` is not measured for this group and reads 0.
- Metric `db.client.connection.count` with `db.client.connection.state` = `used` or `idle`: Prometheus `db_client_connection_count` with labels `db_client_connection_pool_name` and `db_client_connection_state`; Zabbix keys `db.client.connection.count[{name},used]` and `db.client.connection.count[{name},idle]`.
- Metrics `db.client.connection.max` (the configured maximum) and `db.client.connection.pending_requests` (subscribers waiting for a connection): Prometheus `db_client_connection_max` and `db_client_connection_pending_requests`; Zabbix keys `db.client.connection.max[{name}]` and `db.client.connection.pending_requests[{name}]`, discovery `db.client.connection.discovery`, LLD macro `{#NAME}`.
- The pool name is the configured one (`spring.r2dbc.pool.name`, or `ConnectionPoolConfiguration.Builder#name`), else `r2dbc-pool-<n>`, counted from 1 in the order the pools are made. Give the pools of an application different names.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the families `db.client` and `db.client.connection`, shared by every database Module. The group has no template of its own.

## Limits

- Only the statements of the six drivers above have Spans. With another driver there are only the pool gauges.
- MySQL and Oracle connections keep no database, host or port where the agent can read them: their Spans and metrics have no `db.namespace`, `server.address` or `server.port`. MariaDB behind a failover or load-balancing connection has no address.
- MySQL, MariaDB and SQL Server find a statement again by its SQL among the last 16 executions of its connection. A request of the driver with the same SQL, such as a `SELECT 1` of its own on SQL Server, is taken for the application's statement.
- MariaDB and SQL Server: every binding is a Span of its own, and so is every statement of a MariaDB batch without `allowMultiQueries`. A MariaDB batch with it is linked only when its result is subscribed to next on the thread.
- MariaDB runs no code of the driver at a cancel: the outcome `cancel` and the end time are those of the end of the response, which the driver still reads. A cancel while the application has requested nothing can leave the response unread; the Span then expires.
- r2dbc-mysql 1.0.6 (Boot 3.1 and 3.2): a statement without parameters, and a batch of one statement built without multi-statements, have no Span and no call.
- MySQL: a statement on a connection that is already closed has no Span. A connection lost just as another thread reads the response can be recorded as `complete`.
- Oracle: the Span ends when the driver closes its JDBC statement, after the application has consumed the results. A cancel cannot be told apart: its Span ends as `complete` or, when the driver never closes the statement (1.0.0 with a cancelled row stream), expires.
- Oracle: an error is recorded when the driver reports it on the thread that closes the statement; an error while rows are read, or with a close on another thread, is recorded as `complete`. In the latter case the statement that closes next on the thread of the error can be recorded as the failed one, if it has the same SQL or the driver does not name the SQL of the error.
- Oracle: `SELECT 1 FROM sys.dual`, the validation of the driver, has no Span, the application's own either.
- SQL Server: with a fetch size the driver cancels its own request when the result of the cursor is complete; a cancel made inside that step (`RpcQueryMessageFlow$OnCursorComplete#run`) is not reported as `cancel`.
- SQL Server: a statement that the driver ends by its own `statementTimeout` is recorded as `cancel`, without an error: the driver cancels the request, as an application does.
- No Spans for transaction control (`BEGIN`, `COMMIT`, …), for the driver's own queries on a new connection and for the default validation of the pool. The `FETCH` and `CLOSE` statements of a PostgreSQL `RefCursor` have Spans, since the application asks for them. A `validationQuery` configured for the pool is a statement like any other and has its Span.
- A PostgreSQL statement with several bindings is one Span over the requests of all of them. On H2 every binding, every statement of a batch and every part of a `;`-separated SQL is a call and a Span of its own.
- On PostgreSQL the Span covers what the driver sends for the statement, a wait for earlier requests of the same connection included, but not the wait for a connection from the pool.
- `spring.data.entity.name` is there for the operations of `R2dbcEntityTemplate` with a `Query` and for `delete` of an entity. `insert` and `update` of an entity, the fluent API (`select(Class)`, …) and repositories built on them make their statement only when it is subscribed to: they have `spring.r2dbc.api` = `database_client` and no entity.
- H2 finds a statement again by its SQL among the last 16 executions of its connection; when more are assembled before the first is subscribed to, the older ones have no Span, unless one of the 16 has the same SQL.
- A PostgreSQL request without an end the agent sees is not counted. Its Span is dropped after `tracer.async.timeout` (counted in the diagnostic `AsyncExpired`), or earlier, when the driver has let go of the request and the garbage collector has taken it (`AsyncCollected`): a connection closed by the application under a running statement, a full request queue of the driver, a cancel exactly between two bindings.
- A server error of a PostgreSQL statement without parameters is seen when the application reads the result. When it reads it only after the server is ready again, or never, the outcome is `complete`, without `error.type`.
- Every `DatabaseClient` statement made inside a Span holds a place in the tracer's table of Async Spans and handed-over contexts until the first garbage collection after the application has let go of it, `tracer.async.timeout` at the longest. A PostgreSQL statement that was executed but whose request never began (nothing subscribed to its result, or it was cancelled before) holds it until the second. The table has `tracer.async.max` places (default 10000), and these statements share them with every open Async Span (those of running statements and of WebFlux requests included) and every other handed-over context, for example each task that a Reactor scheduler makes inside a Span, as in a WebFlux application. So the statements that fit between two garbage collections are `tracer.async.max` less the places the others take, which can be far fewer than the limit. While the table is full, a statement that is sent has no Span and is not counted, and new Async Spans of other Probe Groups are refused too; a statement made while it was full and sent when there is room again has its Span under that of the sending thread, not under that of its request. `AsyncOverflow` counts what was refused; raise `tracer.async.max` while it grows, unless the refusals come from the fixed limit of the next bullet.
- To find a statement again the agent remembers objects of the driver, at most 100000 of a kind, until they are garbage collected: three for each PostgreSQL statement without parameters, one for each other statement. About 33000 of the former or 100000 of the latter between two garbage collections reach that limit, fewer of each when an application runs both; the statements beyond have no Span and no call, and `AsyncOverflow` counts what was refused here too. This limit is fixed: raising `tracer.async.max` does not change it. The attributes of connections and the entities of `R2dbcEntityTemplate` operations are remembered within the same limit and counted when refused, but cost no Span: a statement whose entity was refused has `spring.r2dbc.api` = `database_client` and no `spring.data.entity.name`, and the attributes of a refused connection are read again for each statement.
- Not recorded: rows read, the time to open a connection, and the borrow time and timeouts of r2dbc-pool.
- The meters of Spring Boot (`r2dbc.pool.*`), Spring's observations and `r2dbc-proxy` are neither read nor registered into.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
