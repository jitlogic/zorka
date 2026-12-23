---
layout: docs
title: "Jetty Web Server"
short: "Jetty"
comment: "7.x, 8.x, 9.x"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 20
doc-idx-3: 20
---

Jetty support has been tested with Jetty 9.x on JDK7.

In order to install zorka agent on Jetty:

* unpack [zorka binary distribution](https://github.com/jitlogic/zorka/releases) in jetty directory and (optionally) rename unpacked directory to
`zorka`;

* edit `<server-home>/bin/jetty.sh` and add the following line at the end:


     JAVA_OPTIONS="$JAVA_OPTIONS -javaagent:<zorka-home>/agent.jar=<zorka-home>"

* if application is running on JDK7, add `-XX:-UseSplitVerifier` to java options;

* adjust zorka.properties if necessary (log files, listen port number etc.);

* for JDK7 add `zorka.spy.compute.frames = yes` to `zorka.properties` or `-XX:-UseSplitVerifier` to JVM startup options;

* for JDK8 add `zorka.spy.compute.frames = yes` to `zorka.properties`;

### Configuration settings

Jetty Module `servers/jetty` (created automatically, its Module Trigger is `org.eclipse.jetty`) implements standard [HTTP](../probes/http.server.md) monitoring, so standard options
for HTTP do apply. Also, consider [SQL](../probes/jdbc.md) and/or [LDAP](../probes/ldap.md) monitoring if your
application uses SQL database(s) or LDAP. There are no other specific settings for Jetty.

HTTP instrumentation can be explicitly disabled by adding `http.server.instrument = no` in `zorka.properties` (this switches off the whole Probe Group `http.server`).

### Zabbix templates

There are no jetty-specific template files. The thread pool and connection gauges (`jetty.threads.*`,
`jetty.connections.count`, discovery by server and connector, read with no MBean registry needed) are in
`templates/zabbix7/zorka_http_server.yaml`; see "Server gauges" of [HTTP server](../probes/http.server.md). Use the
general templates for HTTP, SQL and LDAP.

