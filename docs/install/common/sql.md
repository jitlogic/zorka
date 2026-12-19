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
JDBC driver, calculates some statistics that are exposed as MBeans and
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

* trace SQL calls;


### Configuration properties for SQL monitoring

Settings for SQL statistics:

* `sql.stats = yes` - monitor SQL statistics;

* `sql.stats.mbean = zorka:type=ZorkaStats,name=SqlStats` - mbean for SQL statistics;


SQL tracing:

* `sql.trace = ${tracer}` - enable or disable tracing of SQL requests;

* `sql.trace.time = ${tracer.min.trace.time}` - minimum query execution time to be submitted;
