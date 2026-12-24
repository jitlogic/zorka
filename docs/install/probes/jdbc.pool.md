---
layout: docs
title: "Probe Group jdbc.pool"
short: "jdbc.pool"
comment: "HikariCP, Commons DBCP 2, Tomcat JDBC, Oracle UCP and Vibur connection pools"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 44
---

The Probe Group `jdbc.pool` (Module `jdbc`) monitors the connection pools HikariCP, Commons DBCP 2, Tomcat JDBC, Oracle
UCP and Vibur DBCP: how many connections each pool has in use and idle, its limits, the threads waiting for it, how long
borrowing a connection takes and how often the pool gives up. It opens no Span and needs neither the Probe Group
[jdbc](jdbc.md) nor tracing.

Each pool is noted when it is made and held by weak reference. The agent reads its values on its collector thread; on the
application's threads it only times the borrow.

## Key and default

- Key `jdbc.pool.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jdbc.pool.instrument = no` no pool Probe is registered and no `db.client.connection.*` metric of a JDBC pool is exported. The group has no options.
- The Module `jdbc` is created by its Module Triggers, the packages of the five pools included.

## Libraries and Boot lines

- HikariCP, versions 5.0.1 to 7.1.0; Boot lines 3.0 to 4.2 (managed).
- Commons DBCP 2 (`org.apache.commons:commons-dbcp2`), versions 2.9.0 to 2.14.0; Boot lines 3.0 to 4.2 (managed).
- Tomcat JDBC (`org.apache.tomcat:tomcat-jdbc`), versions 10.1 and 11.0; Boot lines 3.0 to 4.2 (managed).
- Oracle UCP (`com.oracle.database.jdbc:ucp11`), versions 21.7 to 23.26; Boot lines 3.0 to 4.2 (managed).
- Vibur DBCP, version 26.0; Boot lines 3.5 to 4.2.
- These packages have no `jakarta` twin. The hooks are checked on every Boot line that has the library (Probe Coverage Check).

## Probes

- Probe `HIKARI_POOL`: hooks the constructor of `com.zaxxer.hikari.pool.HikariPool`; notes the pool and tracks its gauges.
- Probe `HIKARI_BORROW`: hooks `com.zaxxer.hikari.pool.HikariPool#getConnection(long)`; records the wait time, and a timeout when a `java.sql.SQLTransientConnectionException` is thrown.
- Probe `DBCP2_POOL`: hooks the constructor of `org.apache.commons.dbcp2.PoolingDataSource` (`BasicDataSource` and `ManagedDataSource` make one); tracks the gauges of the object pool behind it.
- Probe `DBCP2_BORROW`: hooks `org.apache.commons.dbcp2.PoolingDataSource#getConnection()`; records the wait time, and a timeout when the `java.sql.SQLException` thrown has a `java.util.NoSuchElementException` as cause (no connection in time, none free with `blockWhenExhausted` off, or a just-created connection that could not be activated or validated).
- Probe `TOMCAT_POOL`: hooks the constructor of `org.apache.tomcat.jdbc.pool.ConnectionPool`; tracks its gauges.
- Probe `TOMCAT_BORROW`: hooks `org.apache.tomcat.jdbc.pool.ConnectionPool#getConnection()` and `#getConnection(String, String)`; records the wait time, and a timeout when a `PoolExhaustedException` is thrown.
- Probe `UCP_POOL`: hooks `oracle.ucp.jdbc.PoolDataSourceImpl#createPoolWithDefaultProperties` and the public `startPool` methods; tracks the gauges of the data source. UCP has no borrow Probe: its wait time and timeouts are copied from its statistics before each collection.
- Probe `VIBUR_POOL`: hooks the constructor of `org.vibur.dbcp.ViburMonitoring`, the object `start()` makes for the pool's MBean while `enableJMX` is on (the default); tracks its gauges.
- Probe `VIBUR_BORROW`: hooks `org.vibur.dbcp.ViburDBCPDataSource#getConnection()`; records the wait time, and a timeout when a `java.sql.SQLTimeoutException` is thrown.

## Trace Types and attributes

- None: the group records metrics only. The Spans of the statements come from the Probe Group [jdbc](jdbc.md).

## Pool names

- Every metric is labelled with the name of the pool, `db.client.connection.pool.name`.
- A pool's own name is used: HikariCP's `poolName` (its `HikariPool-<n>` when none is set; in Spring Boot set it with `spring.datasource.hikari.pool-name`), Tomcat's `name`, UCP's `connectionPoolName`, Vibur's `name` (`p<n>` when none is set).
- A pool without a name of its own is `<type>-<n>`, counted per type from 1 in the order the agent sees the pools: `dbcp2-1` (Commons DBCP 2 has no pool name), `tomcat-jdbc-1`, `ucp-1`. The generated defaults of Tomcat JDBC and UCP change with every start and count as no name.
- Two live pools of one name share the series of wait time and timeouts; the gauges of the second are named `<name>#2`. A UCP pool must not share its name with a pool of another library: its wait time replaces theirs (the timeouts add up). Give the pools of an application different names.
- At most 1,000 live pools are named; the borrows of further ones are counted together, without a pool name.

## Metrics

- Gauges, by library (`–`: the library has no such value and the series does not exist), in the order used, idle, max, pending, idle max, idle min:
    - HikariCP: active connections, idle connections, `maximumPoolSize`, threads awaiting a connection, –, `minimumIdle`;
    - Commons DBCP 2: `numActive`, `numIdle`, `maxTotal`, `numWaiters`, `maxIdle`, `minIdle`;
    - Tomcat JDBC: `active`, `idle`, `maxActive`, `waitCount`, `maxIdle`, `minIdle`;
    - Oracle UCP: borrowed connections, available connections, `maxPoolSize`, pending requests, –, – (its `minPoolSize` is a minimum of all connections, not of idle ones);
    - Vibur DBCP: taken, remaining created, `poolMaxSize`, threads waiting for a permit, –, –.
- Metric `db.client.connection.count` with `db.client.connection.state` = `used` or `idle`: Prometheus `db_client_connection_count` with labels `db_client_connection_pool_name` and `db_client_connection_state`; Zabbix keys `db.client.connection.count[{name},used]` and `db.client.connection.count[{name},idle]`.
- Metrics `db.client.connection.max` and `db.client.connection.pending_requests`: Prometheus `db_client_connection_max` and `db_client_connection_pending_requests`; Zabbix keys `db.client.connection.max[{name}]` and `db.client.connection.pending_requests[{name}]`, discovery `db.client.connection.discovery`, LLD macro `{#NAME}`.
- Metrics `db.client.connection.idle.max` and `db.client.connection.idle.min`: Prometheus `db_client_connection_idle_max` and `db_client_connection_idle_min`; Zabbix keys `db.client.connection.idle.max[{name}]` and `db.client.connection.idle.min[{name}]`, discovery `db.client.connection.idle.discovery`.
- Metric `db.client.connection.wait_time` (seconds, one call per borrow, failed ones included; for UCP the calls are the successful borrows only): Prometheus `db_client_connection_wait_time_seconds` with labels `db_client_connection_pool_name` and `error_type` for failed borrows (not for UCP); Zabbix keys `db.client.connection.wait.calls[{name}]`, `.errors`, `.time`, `.max`, `.avg1`, `.avg5`, `.avg15` and `.threads` with the same argument, discovery `db.client.connection.wait.discovery[]`. `.threads` is not measured and reads 0 (the waiting threads are `db.client.connection.pending_requests`); `.max` reads 0 for UCP.
- Metric `db.client.connection.timeouts` (borrows the pool gave up waiting on): Prometheus `db_client_connection_timeouts_total`; Zabbix key `db.client.connection.timeouts.count[{name}]`, discovery `db.client.connection.timeouts.discovery[]`. The series appears with the first timeout (UCP: with the first reading).
- A limit a library does not have is exported as the library answers it: Commons DBCP 2 `-1`, UCP `2147483647` when no maximum is set.
- When a pool is garbage collected its gauges go; wait time and timeouts are cumulative and stay. With more than 1,000 UCP pool names, the wait time of a name without a live pool restarts from 0 when the name comes back.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the families `db.client.connection`, `db.client.connection.idle`, `db.client.connection.timeouts` and `db.client.connection.wait`, per pool.

## Limits

- Only these five pools have gauges. Others (c3p0, BoneCP, Agroal, the pools of WebLogic, WebSphere and JBoss, Spring's `SimpleDriverDataSource` and `SingleConnectionDataSource`) have none; their statements still get JDBC Spans.
- Not covered: the time to create a connection, the time a connection is kept, abandoned and leaked connections, and pool events such as eviction and failed validation.
- The meters of Spring Boot (`hikaricp.*`, `jdbc.connections`) and pool MBeans are neither read nor registered into.
- Vibur with `enableJMX` off has wait time and timeouts, no gauges. A second Vibur pool of a name whose MBean is already registered gets none either.
- Not hooked: Tomcat's `getConnectionAsync`, the `PerUserPoolDataSource` and `SharedPoolDataSource` of Commons DBCP 2, and UCP's borrow methods.
- UCP's wait time and timeouts are those of its own statistics; its wait time includes the waits that failed, but its number of calls does not, so time divided by calls overstates the wait per borrow of an exhausted pool.
- Not monitored: a UCP `PoolXADataSourceImpl` whose pool is made by its first borrow; one started with the public `startPool()` is.
- The pool name is not put on JDBC Spans.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
