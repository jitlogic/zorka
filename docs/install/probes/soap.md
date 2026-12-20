---
layout: docs
title: "Probe Group soap"
short: "soap"
comment: "SOAP web services: CXF and Axis2"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 80
---

The Probe Group `soap` traces and counts SOAP web service calls, on the server side and in the CXF client. Due to the
variety of web service frameworks there is no single Module for all of them: Modules of specific frameworks are
created automatically by their Module Triggers (see [Built-in Modules](../common/modules.md)), or listed in `modules`,
for example `modules = init, apache/tomcat, apache/axis2`. Module `soap` reads the `soap.*` options; it has no Module
Trigger and is created by the Modules of the frameworks.

## Key and default

- Key `soap.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `soap.instrument = no` the Probes `CXF_SOAP_SERVICE`, `CXF_WS_CLIENT` and `AXIS2_SERVER_INVOKE` are not registered and the metric they feed is not exported.
- Data options: `soap.stats` (keep statistics, default yes), `soap.trace` (trace SOAP calls, default `tracer`; it traces the REST calls of CXF too), `soap.trace.time` (minimum call time of a trace, default `tracer.min.trace.time`), `soap.fetch.xml.in` (capture the incoming XML in Axis 2, default `soap.fetch.xml`) and `soap.fetch.xml` (default yes), and `cxf.stats` (statistics of Apache CXF, default yes). The keys `soap.stats.mbean` and `cxf.stats.mbean` are obsolete and ignored: SOAP statistics are the metric `soap.server.request.duration`.

## Libraries and Boot lines

- Library Apache CXF (Module `apache/cxf`, Module Trigger `org.apache.cxf`), see [CXF](../libs/cxf.md): CXF 3 and older keep the WSDL operation of a message under the key `javax.xml.ws.wsdl.operation`, CXF 4 under `jakarta.xml.ws.wsdl.operation`; the Probe reads both. The hooked classes have the same names in both.
- Library Apache Axis 2 (Module `apache/axis2`, Module Trigger `org.apache.axis2`): server only, incoming messages only.
- Not managed by any Boot line; no e2e stack.

## Probes

- Probe `CXF_SOAP_SERVICE` (Module `apache/cxf`): hooks `org.apache.cxf.transport.ChainInitiationObserver#onMessage`; records the server messages of the class `org.apache.cxf.binding.soap.SoapMessage`, with the WSDL operation as the method. The REST messages are left to the Probe `CXF_REST_SERVICE` of the group `jaxrs`.
- Probe `CXF_WS_CLIENT` (Module `apache/cxf`): hooks `org.apache.cxf.jaxws.JaxWsClientProxy#invoke`; records the calls of web service clients and passes the trace context on.
- Probe `AXIS2_SERVER_INVOKE` (Module `apache/axis2`): hooks `org.apache.axis2.engine.AxisEngine#receive`; records the incoming message with its service, operation, SOAP action and, with `soap.fetch.xml.in`, its envelope.

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`SERVER`, `CLIENT` for `CXF_WS_CLIENT`); attributes `rpc.service`, `rpc.method`, `url.full`, `http.request.method` (CXF server), `soap.action` and `soap.request.envelope` (Axis 2). Names are described in `install/common/names.md`.

## Metrics

- Metric `soap.server.request.duration` (seconds, per service and method): Prometheus `soap_server_request_duration_seconds` with labels `rpc_service`, `rpc_method` (and `error_type` for failed calls); Zabbix keys `soap.server.calls[{#SERVICE},{#METHOD}]`, `soap.server.errors`, `soap.server.time`, `soap.server.max`, `soap.server.avg1`, `soap.server.avg5`, `soap.server.avg15`, `soap.server.threads` and `soap.server.discovery`, LLD macros `{#SERVICE}`, `{#METHOD}`. The key `soap.discovery` is gone; use `soap.server.discovery`.

## Template

- File `templates/zabbix7/zorka_soap.yaml`; templates `Zorka soap` and `Zorka soap active`; items and discovery of the calls, errors and times of SOAP services.

## Limits

- Not covered: Axis 2 clients and replies, the XML of CXF messages (the capture of the old script is not ported), and Spring WS (it joins the group with `005-SPRING-MON/WEB`). Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
