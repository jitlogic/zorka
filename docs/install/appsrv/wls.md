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


For Oracle Weblogic server, [HTTP](../probes/http.server.md) and [EJB](../probes/ejb.md) monitoring support has been
implemented. All other appserver-independent functionalities are available if proper Modules are created
([SQL](../probes/jdbc.md), [LDAP](../probes/ldap.md), [JMX](../probes/jms.md), [SOAP](../probes/soap.md) etc.).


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

HTTP instrumentation for WLS can be explicitly disabled by adding `http.server.instrument = no` in `zorka.properties` (the former WebLogic switch is obsolete, see [http.server](../probes/http.server.md)). EJB instrumentation is switched by `ejb.instrument` (see [EJB](../probes/ejb.md)).


### Zabbix templates


HTTP request handling statistics are the Zabbix key family `http.server` (see [HTTP](../probes/http.server.md)), in `zorka_http_server.yaml`; SQL and LDAP statistics are the family `db.client` (see [SQL](../probes/jdbc.md), [LDAP](../probes/ldap.md)), in `zorka_db.yaml`. EJB statistics are the Zabbix key family `rpc.server` (see [EJB](../probes/ejb.md)), in `zorka_ejb.yaml`; JMS statistics are the key families `messaging.process` and `messaging.client` (see [JMS](../probes/jms.md)), in `zorka_messaging.yaml`.

