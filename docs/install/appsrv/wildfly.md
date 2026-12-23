---
layout: docs
title: "Wildfly"
short: "Wildfly"
comment: "Wildfly 8.x+, EAP 6.x+"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 20
doc-idx-3: 30
---


In addition to standard JVM monitoring, support for Wildfly (Undertow based) provides the following functionalities:

* (zabbix) standard metrics provided by Zorka instrumentation - [HTTP](../probes/http.server.md), [SQL](../probes/jdbc.md),
[EJB](../probes/ejb.md), [LDAP](../probes/ldap.md) etc. (in some cases adequate Modules need to be listed in `modules`
and configured);

* (ZICO) tracing for certain types of requests: [HTTP](../probes/http.server.md), [SQL](../probes/jdbc.md),
[EJB](../probes/ejb.md), [LDAP](../probes/ldap.md) etc.;

* a set of zabbix templates for (most of) above features;

* for JDK7 add `zorka.spy.compute.frames = yes` to `zorka.properties` or `-XX:-UseSplitVerifier` to JVM startup options;

* for JDK8 add `zorka.spy.compute.frames = yes` to `zorka.properties`;

### Agent installation

* unpack [zorka binary distribution](https://github.com/jitlogic/zorka/releases) in Wildfly directory;

* for JDK7 add `zorka.spy.compute.frames = yes` to `zorka.properties` or `-XX:-UseSplitVerifier` to JVM startup options;

* for JDK8 add `zorka.spy.compute.frames = yes` to `zorka.properties`;

Wildfly can work in one of two modes, so there are two procedures for agent configuration:


### Standalone mode

* edit `<server-home>/bin/standalone.conf` and add the following line:


    JAVA_OPTS="$JAVA_OPTS -javaagent:<zorka-home>/zorka.jar=<zorka-home>"


* add zorka bootstrap package to JBoss system modules - find and change the setting in `standalone.conf` file:


    if [ "x$JBOSS_MODULES_SYSTEM_PKGS" = "x" ]; then
       JBOSS_MODULES_SYSTEM_PKGS="org.jboss.byteman,com.jitlogic.zorka.core.spy"
    fi


### Domain mode

In domain mode administrator needs to create separate zorka home directory for every server VM. Each agent instance has
to listen on separate ports and use separate log/trace files.

* edit `<server-home>/bin/standalone.conf` and add the following line:

* add zorka bootstrap package to JBoss system modules - find and change the setting in `domain.conf` file:


    if [ "x$JBOSS_MODULES_SYSTEM_PKGS" = "x" ]; then
       JBOSS_MODULES_SYSTEM_PKGS="org.jboss.byteman,com.jitlogic.zorka.core.spy"
    fi

* add java agent option to default JVM configuration in `host.xml`:


    <jvms>
        <jvm name="default">
            <jvm-options>
                <option value="-server"/>
                <option value="-javaagent:<zorka-root>/zorka.jar=<zorka-root>/zorka"/>
            </jvm-options>
        </jvm>
    </jvms>


* add `zorka.home.dir` system property to each server JVM:


    <servers>
        <server name="server-one" group="main-server-group" auto-start="true">
            <system-properties>
                <property name="zorka.home.dir" value="<zorka-root>/server1"/>
            </system-properties>
        </server>
        <server name="server-two" group="main-server-group" auto-start="true">
            <system-properties>
                <property name="zorka.home.dir" value="<zorka-root>/server2"/>
            </system-properties>
            <socket-bindings port-offset="150"/>
        </server>
        <server name="server-three" group="other-server-group" auto-start="false">
            <socket-bindings port-offset="250"/>
        </server>
    </servers>


### Configuration Settings

HTTP monitoring and tracing is done by Module `servers/undertow`, which is created automatically (its Module Trigger is
`io.undertow`). It implements standard [HTTP](../probes/http.server.md) monitoring, so standard options for HTTP apply. HTTP
instrumentation can be explicitly disabled by adding `http.server.instrument = no` in `zorka.properties`.

`ejb` and `servers/jbossejb` have no Module Trigger, and `jms` should exist before the first JMS classes load, so list
all three in `modules`:

    modules = init, ejb, servers/jbossejb, jms

Here `servers/jbossejb` instruments EJB calls (see [EJB](../probes/ejb.md)) and `jms` monitors JMS communications (see
[JMS](../probes/jms.md)). Also, consider [SQL](../probes/jdbc.md) and/or [LDAP](../probes/ldap.md) monitoring if your
applications use SQL database(s) or LDAP: those Modules are created automatically as soon as the JDBC drivers or LDAP
client classes are loaded. There are no other specific settings for Wildfly.


### Tracing Wildfly

By adding `tracer = yes` to `zorka.properties`. EJB3 and HTTP requests are supported out of the box (EJB requires
Module `servers/jbossejb` to be listed in `modules`, as above). Tracing of LDAP, SQL will be enabled as soon as proper
Modules are created. See [Tracer](../common/tracer.md) for more information.


### Zabbix Templates for Wildfly

HTTP request handling statistics are the Zabbix key family `http.server` (see [HTTP](../probes/http.server.md)), in `zorka_http_server.yaml`; SQL and LDAP statistics are the family `db.client` (see [SQL](../probes/jdbc.md), [LDAP](../probes/ldap.md)), in `zorka_db.yaml`. EJB statistics are the Zabbix key family `rpc.server` (see [EJB](../probes/ejb.md)), in `zorka_ejb.yaml`; JMS statistics are the key families `messaging.process` and `messaging.client` (see [JMS](../probes/jms.md)), in `zorka_messaging.yaml`.

