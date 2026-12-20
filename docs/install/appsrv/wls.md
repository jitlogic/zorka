---
layout: docs
title: "Weblogic AS"
short: "Weblogic"
comment: "Oracle Weblogic"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 20
doc-idx-3: 60
---


For Oracle Weblogic server, [HTTP](../common/http.md) and [EJB](../common/ejb.md) monitoring support has been
implemented. All other appserver-independent functionalities are available if proper Modules are created
([SQL](../common/sql.md), [LDAP](../common/ldap.md), [JMX](../common/jms.md), [SOAP](../common/soap.md) etc.).


### Agent installation


Directory convention:

    ${MW_HOME}    - installation directory
    ${WL_HOME}    - instance directory
    ${WL_HOME}/server/bin/setWLSEnv.sh      - environment variables configuration script


* unpack zorka agent files in `$WL_HOME` directory;


* edit `startWebLogic.sh` script for configured server instance and add the following JVM options:


    -javaagent:${WL_HOME}/zorka/zorka.jar/${WL_HOME}/zorka
    -Djavax.management.builder.initial=weblogic.management.jmx.mbeanserver.WLSMBeanServerBuilder



* edit `${WL_HOME}/lib/weblogic.policy` and add the following rule:


    grant codeBase "file:@WL_HOME/zorka/-" {
        permission java.security.AllPermission;
    };


### Configuration options


There are no WLS-specific configuration options for WebLogic right now (yet some may appear in future releases) except
disabling HTTP instrumentation feature.

HTTP instrumentation for WLS can be explicitly disabled by adding `http.instrument.wls = no` in `zorka.properties`.


### Zabbix templates


In addition some generic templates can be used:

* `Template_Zorka_HTTP.xml` - HTTP request handling statistics;

* `Template_Zorka_LDAP.xml` - statistics for LDAP queries (if Module `ldap` is created);

* `Template_Zorka_SQL.xml` - statistics for SQL queries (if some JDBC Module is created);

EJB and JMS statistics have no templates: they are the Zabbix key families `rpc.server` (see [EJB](../common/ejb.md)) and `messaging.process`, `messaging.client` (see [JMS](../common/jms.md)).

