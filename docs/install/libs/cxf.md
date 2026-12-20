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

The CXF Probes belong to the Probe Groups [SOAP](../probes/soap.md) (`CXF_SOAP_SERVICE`, `CXF_WS_CLIENT`) and
[REST](../probes/jaxrs.md) (`CXF_REST_SERVICE`). CXF uses one request processing chain for all protocols, so its
statistics and tracing are switched by the keys below, not by `soap.stats`, `rest.stats` or `rest.trace`.

### Configuration options

* `cxf.stats = yes` - enables or disables CXF statistics, which are the metrics `soap.server.request.duration` and
`jaxrs.server.request.duration`;

* `soap.instrument = yes` - registers the Probes `CXF_SOAP_SERVICE` and `CXF_WS_CLIENT` (see [SOAP](../probes/soap.md));

* `jaxrs.instrument = yes` - registers the Probe `CXF_REST_SERVICE` (see [REST](../probes/jaxrs.md));

* `soap.trace = ${tracer}` - enables or disables tracing of SOAP and REST messages on the server and of web service
client calls;

* `soap.trace.time = ${tracer.min.trace.time}` - minimum trace time of SOAP server and client traces, in milliseconds;

* `rest.trace.time = ${tracer.min.trace.time}` - minimum trace time of REST server traces, in milliseconds;

* `cxf.stats.mbean` - obsolete and ignored (logs a warning when set): statistics are the metrics named above;

### Zabbix keys

CXF services are `http` Spans (`span.kind=SERVER`; `CLIENT` for the web service client). SOAP messages have
`rpc.method` and are served by the keys of the family `soap.server`, REST messages have `url.query` and are served by
the family `jaxrs.server` (see [SOAP](../probes/soap.md) and [REST](../probes/jaxrs.md)).

The Zabbix templates for these families are in `templates/zabbix7/zorka_soap.yaml` and `templates/zabbix7/zorka_jaxrs.yaml`.



