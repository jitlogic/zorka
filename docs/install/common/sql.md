---
layout: docs
title: "SQL Monitoring"
short: "SQL"
comment: "monitoring JDBC communication"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 50
---


Zorka agent can monitor and trace SQL queries as seen by JDBC driver methods. It instruments `execute*()` methods of
JDBC driver, records the duration of every call in the metric `db.client.operation.duration` and
submits execution details via tracer.  Common SQL queries profiling and monitoring functionality is implemented in
Module `sql`. There is a set of ready to use Modules for various databases, each created automatically when its
JDBC driver classes are loaded:

* `jdbc/db2` - IBM DB2 database;

* `jdbc/h2` - H2 database;

* `jdbc/jtds` - jTDS driver (Microsoft SQL Server and Sybase);

* `jdbc/mssql` - Microsoft SQL Server (`sqljdbc4` driver from Microsoft);

* `jdbc/mysql` - MySQL (standard `mysql-connector` driver);

* `jdbc/oracle` - Oracle (`ojdbc6` driver);

* `jdbc/pgsql` - PostgreSQL (standard `jdbc4` driver);

* `jdbc/wasjdbc` - Websphere JDBC wrapper driver; it should work for Websphere Application Server regardless of
underlying database, granted that applications use Websphere resource adapters and do not use JDBC drivers directly
(nor via custom pooling implementations);

SQL monitoring provides the following features:

* performance statistics - the metric `db.client.operation.duration` (Zabbix keys `db.client.*`);

* trace SQL calls;


### Attributes of SQL calls

Every SQL call is a Span of Trace Type `db` with these attributes:

* `db.query.text` - the SQL text;

* `db.system.name` - `postgresql`, `mysql`, `oracle.db`, `microsoft.sql_server`, `sap.ase` (jTDS Sybase), `ibm.db2`, `h2database`, or `other_sql`
(the jTDS driver tells it by the JDBC URL);

* `server.address`, `server.port`, `db.namespace` - host, port and database name; where the driver knows the JDBC URL
(PostgreSQL, Oracle, H2, jTDS) they are parsed from it, MySQL and Microsoft SQL Server know only the database name
(`db.namespace`), DB2 gives none;

* `db.client.connection.pool.name` - the JNDI name of the data source (Websphere JDBC wrapper driver);

* `db.query.parameter.0`, `db.query.parameter.1`, ... - parameters of a prepared statement (PostgreSQL, only with
`sql.params = yes`).

The JDBC URL itself is never recorded: user names, passwords and connection properties in it are dropped.


### Metrics and Zabbix keys

Calls are counted in the metric `db.client.operation.duration` (seconds) with the labels `db.system.name`,
`db.namespace` (the database name, empty when it is unknown or longer than 64 characters), `db.operation.name`
(empty for SQL), `db.collection.name` (empty for SQL) and `server.address` (empty for SQL), in this order; the metric
is shared with LDAP and the data stores. Failed calls count as errors with the `error.type` of the exception class. The Zabbix keys of the family
`db.client` read it, with the label values as arguments, for example:

* `db.client.calls[postgresql,shop]` - number of calls to database `shop`, `db.client.calls[]` - all calls;

* `db.client.errors[postgresql]` - number of failed calls;

* `db.client.time[...]`, `db.client.max[...]`, `db.client.avg1[...]`, `db.client.avg5[...]`, `db.client.avg15[...]` -
time statistics;

* `db.client.discovery` - low level discovery of the series, macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`,
`{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`.

The keys `sql.discovery`, `sql.calls`, `sql.errors`, `sql.peak`, `sql.avg5` and `sql.avg15` are gone; use the keys
above. The Zabbix 7.0 templates of the family are in `templates/zabbix7/zorka_db.yaml` (templates `Zorka db` and
`Zorka db active`). With `sql.tags = yes` calls are also counted in the metric
`zorka.tag.duration`, labelled `zorka.tag.group` (`sql`) and `zorka.tag` (the tag of the statement), read with
`zorka.tag.calls[sql,<tag>]` and the other `zorka.tag.*` keys.


### Configuration properties for SQL monitoring

Settings for SQL statistics:

* `sql.stats = yes` - record SQL statistics in the metrics;

* `sql.stats.mbean` - obsolete and ignored (logs a warning when set): the statistics are no longer kept in an MBean;


SQL tracing:

* `sql.trace = ${tracer}` - enable or disable tracing of SQL requests;

* `sql.trace.time = ${tracer.min.trace.time}` - minimum query execution time to be submitted;
