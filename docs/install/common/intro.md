---
layout: docs
title: "Introduction to Zorka"
short: "Intro"
comment: "overview"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 5
---

Administrator installing and configuring zorka agent should start with reading agent basic section and then
proceed straight to instruction specific for application server on which agent is configured. After having
basic agent configuration up and running administrator can alter settings for various monitored components
or configure application profiling.

### Read prior to installation

The [Getting Started](start.md) section contains basic information about agent, 
layout of unpacked agent directory and some common options. General information contained here will be useful 
when installing agent on particular application server.

### Basic instructions (application server specific)

There is a set of instructions for various application servers: [Tomcat](../appsrv/tomcat.md),
[Jetty](../appsrv/jetty.md), [Wildfly](../appsrv/wildfly.md),
[Glassfish](../appsrv/glassfish.md) and [Oracle WebLogic](../appsrv/wls.md). With one of
these instructions administrator can perform basic installation and configuration.

### More configuration options

More detailed description of configuration options for particular subsystems (common across application servers)
is located in Common options section: [JVM](jvm.md), [HTTP server](../probes/http.server.md),
[HTTP client](../probes/http.client.md), 
[SOAP](../probes/soap.md), [SQL](../probes/jdbc.md), [EJB](../probes/ejb.md), 
[JMS](../probes/jms.md), [LDAP](../probes/ldap.md).
Popular libraries and application frameworks are also supported out of the box:
[Spring](../libs/spring.md), [Quartz](../probes/jobs.md) and
[CXF](../libs/cxf.md) are supported, more to come. The complete list of built-in Modules is in
[Built-in Modules](modules.md).
An application can mark its own methods for tracing and metrics: see [Annotations](../probes/annotations.md).

### Application profiling (tracing)

When configuring full application tracing, [ZICO collector](../monitor/zico.md) needs to be installed first.
Tracing requires some more extensive testing and possibly agent tuning which is described in
[tracer configuration section](tracer.md).

### Supported monitoring systems

Out of the box support is currently provided for [Zabbix](../monitor/zabbix.md).
There is a set of templates for common cases, yet administrator can define its own
tailored specifically for monitored application.

