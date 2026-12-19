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
JDBC driver, calculates some statistics that are exposed as MBeans, logs problematic (or long running methods) and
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

* performance statistics - presented via JMX;

* slow SQL calls and SQL errors logging;

* trace SQL calls;

SQL support also has capability of logging slow SQL queries and SQL errors. As it is
integrated with [trap settings](traps.md), standard properties like `traps.slow`, `traps.error`,
`traps.file` etc. can be used to configure slow/error logs. See [trap settings](traps.md) for more
details.


### Configuration properties for SQL monitoring

Settings for SQL statistics:

* `sql.stats = yes` - monitor SQL statistics;

* `sql.stats.mbean = zorka:type=ZorkaStats,name=SqlStats` - mbean for SQL statistics;


SQL tracing:

* `sql.trace = yes` - enable or disable tracing of SQL requests;

* `sql.trace.time = 1000` - minimum query execution time to be submitted;


Slow SQL query log:

* `sql.slow = ${traps.slow}` - enable or disable slow query log;

* `sql.slow.time = 5000` - minimum query time;

* `sql.slow.file.max = 8M` - maximum slow query log file size;

* `sql.slow.file.num = 8` - maximum number of archived log files;

* `sql.slow.file.path = ${zorka.log.dir}/sql-slow.log` - path to slow query log file;

* `sql.slow.format = [${TIME}] ${DB}: ${SQL}` - query log messages format;


SQL error log settings:

* `sql.error = ${traps.error}` - enable or disable SQL error log;

* `sql.error.file.max = 8M` - maximum error log file size;

* `sql.error.file.num = 8` - maximum number of archived error logs;

* `sql.error.file.path = ${zorka.log.dir}/sql-error.log` - path to log file;

* `sql.error.format = [${TIME}] ${DB}: ${SQL} -> ${ERR}` - query log messages format;

