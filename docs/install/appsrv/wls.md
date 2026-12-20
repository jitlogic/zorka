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


For Oracle Weblogic server, [HTTP](../common/http.md) and [EJB](../probes/ejb.md) monitoring support has been
implemented. All other appserver-independent functionalities are available if proper Modules are created
([SQL](../common/sql.md), [LDAP](../common/ldap.md), [JMX](../common/jms.md), [SOAP](../probes/soap.md) etc.).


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

HTTP instrumentation for WLS can be explicitly disabled by adding `http.server.instrument = no` in `zorka.properties`; the key `http.instrument.wls` is obsolete and ignored (the agent logs one warning when it is set). EJB instrumentation is switched by `ejb.instrument` (see [EJB](../probes/ejb.md)).


### Zabbix templates


SQL and LDAP statistics have no templates: they are the Zabbix key family `db.client` (see [SQL](../common/sql.md), [LDAP](../common/ldap.md)). HTTP request handling statistics have no template either: they are the Zabbix key family `http.server` (see [HTTP](../common/http.md)). EJB and JMS statistics have no templates either: they are the Zabbix key families `rpc.server` (see [EJB](../probes/ejb.md)) and `messaging.process`, `messaging.client` (see [JMS](../common/jms.md)).

