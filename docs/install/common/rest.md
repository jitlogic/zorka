---
layout: docs
title: "RESTful services"
short: "REST"
comment: "monitoring REST"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 90
---


Due to variety of RS frameworks, there is no single Module enabling monitoring for all of them. Modules for specific
frameworks are available instead - in similiar manner to monitoring of speficic JDBC drivers. Currently supported
frameworks are (more to come):

* `apache/cxf` - [Apache CXF](../libs/cxf.md);

* `libs/jersey` - Jersey 2.x (no message content recorded yet);

REST requests are `http` Spans (`span.kind=SERVER`) with `url.full` (Jersey), `url.query` (CXF) and
`http.request.method`; their duration is the metric `jaxrs.server.request.duration` by HTTP method, with the Zabbix
keys `jaxrs.server.calls`, `errors`, `time`, `max`, `avg1`, `avg5`, `avg15` and `discovery`.


### Enabling REST instrumentation

Modules of the supported frameworks are created automatically as soon as the framework classes are loaded. To enable
one explicitly, list it in `modules` in `zorka.properties`, for example:

    modules = init, apache/tomcat, apache/cxf


### Tracing REST requests

Tracing of REST requests will be enabled automatically as soon as `tracer = yes` is set in `zorka.properties`.
Administrator can disable REST tracing by adding `rest.trace = no` to `zorka.properties` and can set minimum execution
time threshold for traced SOAP calls using `rest.trace.time` option.

Tracing collects request and reply XML/JSON messages by default. It can be disabled using `rest.fetch.args` option.


### Configuration options reference

Settings for REST monitoring:

* `rest.stats = yes` - enable REST statistics;

* `rest.stats.mbean` - obsolete: REST statistics are the metric `jaxrs.server.request.duration`; the agent logs a
warning when the key is set;


Tracing REST requests:

* `rest.trace = ${tracer}` - enable or disable tracing of REST requests;

* `rest.trace.time = ${tracer.min.trace.time}` - minimum request execution time to be submitted;

