---
layout: docs
title: "Apache Tomcat"
short: "Tomcat"
comment: "6.x, 7.x, 8.x, 9.x"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 20
doc-idx-3: 10
---

Tomcat monitoring provides the following things:

* thread pool and connection gauges of embedded Tomcat (Spring Boot), read from the connectors' endpoints with no MBean
registry needed - see "Server gauges" of [HTTP server](../probes/http.server.md); request processors of a standalone Tomcat
are read from its Catalina MBeans by the template;

* standard metrics provided by Zorka instrumentation - [HTTP](../probes/http.server.md), [SQL](../probes/jdbc.md),
 [LDAP](../probes/ldap.md) etc. (in some cases adequate Modules need to be created and configured);

* tracing for certain types of requests: [HTTP](../probes/http.server.md), [SQL](../probes/jdbc.md) etc.;

* zabbix templates for (most of) above features: both common features and the gauges have some ready to use templates;

### Agent installation

In order to install zorka agent on Tomcat:

* unpack [zorka binary distribution](https://github.com/jitlogic/zorka/releases) in tomcat directory and (optionally) rename unpacked directory to `zorka`;

* edit `<server-home>/bin/catalina.conf` and add the following line at the end:


     CATALINA_OPTS="$CATALINA_OPTS -javaagent:<zorka-home>/agent.jar=<zorka-home>"


* adjust other settings in `zorka.properties` if necessary (log files, listen port number etc.);

* for JDK7 add `zorka.spy.compute.frames = yes` to `zorka.properties` or `-XX:-UseSplitVerifier` to JVM startup options;

* for JDK8 add `zorka.spy.compute.frames = yes` to `zorka.properties`;

### Configuration settings

Tomcat Modules `apache/tomcat` and `apache/catalina` (created automatically, their Module Triggers are `org.apache.tomcat`, `org.apache.catalina` and `org.apache.coyote`) implement standard [HTTP](../probes/http.server.md) monitoring, so standard options
for HTTP do apply. Also, consider [SQL](../probes/jdbc.md) and/or [LDAP](../probes/ldap.md) monitoring if your
application uses SQL database(s) and/or LDAP. Modules for frameworks and libraries, eg. [Spring](../libs/spring.md)
should also be considered. There are no specific settings for Tomcat.

HTTP instrumentation can be explicitly disabled by adding `http.server.instrument = no` in `zorka.properties` (this switches off the whole Probe Group `http.server`).


### Tracing tomcat

By adding `tracer = yes` to `zorka.properties`. HTTP requests are supported out of the box. Tracing of LDAP, SQL will
be enabled automatically as soon as proper Modules are created and `tracer = yes` option is present.
Additional Modules for applications, frameworks etc. can add their own types of traces that will be collected.

Depending on application and libraries it uses, additions [tracer tuning](../common/tracer.md) might be necessary.


### Zabbix templates

`templates/zabbix7/zorka_apache-tomcat.yaml` has the Zabbix 7.0 templates `Zorka apache-tomcat` and
`Zorka apache-tomcat active`; with low-level discovery they monitor the request processors (AJP/HTTP traffic) and
thread pools of a standalone Tomcat through its Catalina MBeans. The other MBean based Tomcat keys of earlier releases
are removed: thread utilisation and request figures come from the gauges and metrics below (see
[HTTP server](../probes/http.server.md)), and the JSP statistics have no replacement.

The thread pool and connection gauges (`tomcat.threads.*`, `tomcat.connections.*`, discovery by connector) and the
HTTP request handling statistics (family `http.server`) are in `zorka_http_server.yaml` (see
[HTTP server](../probes/http.server.md)); SQL and LDAP statistics are the family `db.client` (see
[SQL](../probes/jdbc.md), [LDAP](../probes/ldap.md)), in `zorka_db.yaml`.
