---
layout: docs
title: "Apache CXF"
short: "CXF"
comment: "1.x, 2.x"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 40
doc-idx-3: 20
---

Apache CXF is a services framework for implementing services and clients in Java that communicate using various
protocols, eg. SOAP, REST, CORBA, XML-RPC etc. Currently zorka agent provides support for [SOAP](../probes/soap.md)
and [REST](../probes/jaxrs.md) monitoring. CXF monitoring is provided by Module `apache/cxf`, which is created automatically when CXF classes are loaded (its
Module Trigger is `org.apache.cxf`). To create it explicitly, list it in `modules`, for example:

    modules = init, apache/tomcat, apache/cxf

Most of [SOAP](../probes/soap.md) and [REST](../probes/jaxrs.md) configuration properties work for CXF except for
statistics. This is because CXF uses common request processing chain for all protocols and statistics are collected
in single place. CXF statistics are collected in CXF-specific mbeans and have dedicated zabbix template.

### Intercepting incoming and outgoing messages

Note that CXF integration intercepts input and output streams in CXF message processing chain and installs
its own wrappers in place of intercepted streams. This is relatively fresh functionality, so be sure to test your
application thoroughly prior to enabling CXF support in production setting.

### Configuration options

* `cxf.stats = yes` - enables or disables statistics aggregation;

* `cxf.stats.mbean` - obsolete: SOAP messages are counted in the metric `soap.server.request.duration` and REST ones
in `jaxrs.server.request.duration`; the agent logs a warning when the key is set;

### Zabbix keys

CXF services are `http` Spans (`span.kind=SERVER`; `CLIENT` for the web service client). SOAP messages have
`rpc.method` and are served by the keys of the family `soap.server`, REST messages have `url.query` and are served by
the family `jaxrs.server` (see [SOAP](../probes/soap.md) and [REST](../probes/jaxrs.md)).



