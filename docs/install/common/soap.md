---
layout: docs
title: "SOAP Web Services"
short: "SOAP"
comment: "web services"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 80
---

Due to variety of WS frameworks, there is no single Module enabling monitoring for all of them. Modules for specific
frameworks are available instead - in similiar manner to monitoring of speficic JDBC drivers. Currently supported
frameworks are (more to come):

* `apache/axis2` - Apache Axis 2 (server only, currently intercepts only incoming message);

* `apache/cxf` - [Apache CXF](../libs/cxf.md);

Both Modules are created automatically by their Module Triggers (see [Built-in Modules](modules.md)).

SOAP calls are `http` Spans (`span.kind=SERVER`; `CLIENT` for the CXF client) with `rpc.service` and `rpc.method`;
their duration is the metric `soap.server.request.duration` by service and method, with the Zabbix keys
`soap.server.calls`, `errors`, `time`, `max`, `avg1`, `avg5`, `avg15` and `discovery`. The key `soap.discovery` is gone;
use `soap.server.discovery`.

### Enabling SOAP instrumentation

Modules of the supported frameworks are created automatically as soon as the framework classes are loaded. To enable
one explicitly, list it in `modules` in `zorka.properties`, for example:

    modules = init, apache/tomcat, apache/axis2


### Tracing SOAP requests

Tracing of SOAP requests will be enabled automatically as soon as `tracer = yes` is set in `zorka.properties`.
Administrator can disable SOAP tracing by adding `soap.trace = no` to `zorka.properties` and can set minimum execution
time threshold for traced SOAP calls using `soap.trace.time` option.

Tracing collects request and reply XML messages by default. It can be disabled using `soap.fetch.xml` option.
For Axis 2 only interception of incoming messages is currently supported.


### Configuration options reference

Settings for SOAP monitoring:

* `soap.stats = yes` - enable SOAP statistics;

* `soap.stats.mbean` - obsolete: SOAP statistics are the metric `soap.server.request.duration`; the agent logs a
warning when the key is set;


Tracing SOAP requests:

* `soap.trace = ${tracer}` - enable or disable tracing of SOAP requests;

* `soap.trace.time = ${tracer.min.trace.time}` - minimum request execution time to be submitted;


Intercepting SOAP messages:

* `soap.fetch.xml = yes` - enables or disables intercepting of incoming and outgoing SOAP messages;

* `soap.fetch.xml.limit = 65536` - this option limits how big intercepted messages can be; if message exceeds
this threshold, it will be truncated before submitting to ZICO collector;

* `soap.fetch.xml.in = yes` - enables or disables intercepting of incoming SOAP messages;

* `soap.fetch.xml.out = yes` - enables or disables intercepting of outgoing SOAP messages;




