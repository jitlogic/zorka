---
layout: docs
title: "Probe Group jaxrs"
short: "jaxrs"
comment: "RESTful services: CXF and Jersey"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 50
---

The Probe Group `jaxrs` traces and counts the requests of RESTful services (JAX-RS). Due to the variety of REST
frameworks there is no single Module for all of them: Modules of specific frameworks are created automatically by
their Module Triggers, or listed in `modules`, for example `modules = init, apache/tomcat, apache/cxf`. Module `rest`
reads the `rest.*` options; it has no Module Trigger and is created by the Modules of the frameworks. Jersey
(`libs/jersey`) reads the same `rest.*` options and joins the group with `005-SPRING-MON/WEB`; until then its Probes
and its copy of the metric are not switched by `jaxrs.instrument`.

## Key and default

- Key `jaxrs.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jaxrs.instrument = no` the Probe `CXF_REST_SERVICE` is not registered and the metric it feeds is not exported.
- Data options: `rest.stats` (keep statistics, default yes), `rest.trace` (trace REST requests, default `tracer`), `rest.trace.time` (minimum request time of a trace, default `tracer.min.trace.time`) and `cxf.stats` (statistics of Apache CXF, default yes). The keys `rest.stats.mbean` and `cxf.stats.mbean` are obsolete and ignored: REST statistics are the metric `jaxrs.server.request.duration`.

## Libraries and Boot lines

- Library Apache CXF (Module `apache/cxf`, Module Trigger `org.apache.cxf`), see [CXF](../libs/cxf.md). The Probe hooks CXF classes, which have the same names under `javax` and under `jakarta`, so one Probe serves both namespaces; no version range is tested.
- Library Jersey 2.x (Module `libs/jersey`, no message content recorded yet), described by `rest.*` options and joined to the group with `005-SPRING-MON/WEB`.
- Not managed by any Boot line; no e2e stack.

## Probes

- Probe `CXF_REST_SERVICE` (Module `apache/cxf`): hooks `org.apache.cxf.transport.ChainInitiationObserver#onMessage`; records the server messages that are not SOAP messages and carry an HTTP method (`org.apache.cxf.request.method`). Any other message is left to the Probe `CXF_SOAP_SERVICE` of the group `soap`, or ignored.

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`SERVER`); attributes `url.full`, `url.query` (the query string without the question mark) and `http.request.method`. Names are described in `install/common/names.md`.

## Metrics

- Metric `jaxrs.server.request.duration` (seconds, per HTTP method): Prometheus `jaxrs_server_request_duration_seconds` with labels `http_request_method` (and `error_type` for failed requests); Zabbix keys `jaxrs.server.calls[{#METHOD}]`, `jaxrs.server.errors`, `jaxrs.server.time`, `jaxrs.server.max`, `jaxrs.server.avg1`, `jaxrs.server.avg5`, `jaxrs.server.avg15`, `jaxrs.server.threads` and `jaxrs.server.discovery`, LLD macro `{#METHOD}`.

## Template

- File `templates/zabbix7/zorka_jaxrs.yaml`; templates `Zorka jaxrs` and `Zorka jaxrs active`; items and discovery of the calls, errors and times of REST requests by HTTP method.

## Limits

- Not covered: REST frameworks other than CXF and Jersey (Spring MVC controllers are described with the Spring pages), and the content of request and reply messages. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
