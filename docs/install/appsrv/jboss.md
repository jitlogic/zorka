---
layout: docs
title: "JBoss 5.x,6.x"
short: "JBoss"
comment: "5.x, 6.x, EAP 5.x"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 20
doc-idx-3: 40
---


* unpack [zorka binary distribution](https://github.com/jitlogic/zorka/releases) in jboss server directory and (optionally) rename unpacked directory to `zorka`;

* edit `<jboss-home>/bin/run.conf` and add the following line at the end:


    JAVA_OPTS="$JAVA_OPTS -javaagent:<jboss-home>/zorka/zorka.jar=<jboss-home>/zorka"


* adjust zorka.properties if necessary (log files, listen port number etc.);

* import appropriate templates into Zabbix;


### Configuration Settings

JBoss integration script implement standard [HTTP](../common/http.md)/[EJB](../common/ejb.md) monitoring, so standard options
for HTTP and EJB apply. Also, consider [SQL](../common/sql.md) and/or [LDAP](../common/ldap.md) monitoring if your applications
use SQL database(s) or LDAP. There are no other specific settings for JBoss.

HTTP instrumentation for JBoss 5.x/6.x/7.x can be explicitly disabled by adding `http.instrument.catalina = no` 
in `zorka.properties`. For Wildfly 8.x or newer use `http.instrument.undertow` property.


### Zabbix Templates

Aside of general purpose HTTP/EJB/SQL/LDAP templates This script defines `jboss` namespace containing set of helper functions that are used in conjunction with the following
zabbix templates:

* `Template_Zorka_JBoss.xml` - basic information about JBoss;

* `Template_Zorka_JBoss4_EJB3.xml` - EJB3 metrics for JBoss 4.2;

* `Template_Zorka_JBoss4_JCA.xml` - JCA metrics for JBoss 4.2;

* `Template_Zorka_JBoss4_MQ.xml` - MQ metrics for JBoss 4.2;

* `Template_Zorka_JBoss5_EJB3.xml` - EJB3 metrics for JBoss 5.1;

* `Template_Zorka_JBoss5_JCA.xml` - JCA metrics for JBoss 5.1;

* `Template_Zorka_JBoss5_MQ.xml` - MQ metrics for JBoss 5.1;

* `Template_Zorka_JBoss_RequestProcessors.xml` - request processing metrics for all JBoss versions prior to 7.0;

* `Template_Zorka_JBoss_Servlets.xml` - servlet execution metrics for all JBoss versions prior to 7.0;

* `Template_Zorka_JBoss_ThreadPools.xml` - thread pools for all JBoss versions prior to 7.0;

* `Template_Zorka_JBoss_WebSessions.xml` - web sessions for all JBoss versions prior to 7.0;


In addition some generic templates can be used:

* `Template_Zorka_Audit.xml` - if auditing is enabled;

* `Template_Zorka_EJB.xml` - EJB call execution statistics;

* `Template_Zorka_HTTP.xml` - HTTP request handling statistics;

* `Template_Zorka_LDAP.xml` - statistics for LDAP queries (if `ldap.bsh` is loaded);

* `Template_Zorka_SQL.xml` - statistics for SQL queries (if some JDBC monitoring script is loaded);

* `Template_Zorka_JMS.xml` - statistics for JMS communications;

