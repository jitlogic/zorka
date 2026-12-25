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

The Probe Group `jaxrs` covers the RESTful services (JAX-RS) of Apache CXF and Jersey. CXF requests are traced and
counted here; Jersey requests add their resource method and route to the `http` server Span of the servlet container.
Due to the variety of REST frameworks there is no single Module for all of them: Modules of specific frameworks are
created automatically by their Module Triggers, or listed in `modules`, for example
`modules = init, apache/tomcat, apache/cxf`. Module `rest` reads the `rest.*` options; it has no Module Trigger and is
created by the Modules of the frameworks.

## Key and default

- Key `jaxrs.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jaxrs.instrument = no` the Probes `CXF_REST_SERVICE` and `JERSEY_RESOURCE` are not registered (a Jersey request is then a plain servlet request, without resource method and route) and the metric CXF feeds is not exported.
- Data options of Apache CXF (Jersey reads none of the `rest.*` options): `rest.stats` (keep statistics, default yes), `rest.trace` (trace REST requests, default `tracer`), `rest.trace.time` (minimum request time of a trace, default `tracer.min.trace.time`) and `cxf.stats` (statistics of Apache CXF, default yes). The keys `rest.stats.mbean` and `cxf.stats.mbean` are obsolete and ignored: REST statistics are the metric `jaxrs.server.request.duration`.

## Libraries and Boot lines

- Library Apache CXF (Module `apache/cxf`, Module Trigger `org.apache.cxf`), see [CXF](../libs/cxf.md). The Probe hooks CXF classes, which have the same names under `javax` and under `jakarta`, so one Probe serves both namespaces; no version range is tested.
- Library Jersey (Module `libs/jersey`, Module Trigger `org.glassfish.jersey`): Jersey 3.1 (`jakarta.ws.rs` 3.1) managed by the Boot lines 3.0 to 3.5, Jersey 4.0 by the Boot lines 4.0 to 4.2, both started by the e2e stack `web-servlet` (Tomcat, Jetty, and Undertow on 3.x). The Probe hooks Jersey's own classes (`org.glassfish.jersey.*`), which have the same names in every version, so one Probe serves all of them. Jersey requests are measured by `http.server.request.duration` of the Probe Group `http.server`, labelled with the route.
- Apache CXF is not managed by any Boot line; no e2e stack.

## Probes

- Probe `CXF_REST_SERVICE` (Module `apache/cxf`): hooks `org.apache.cxf.transport.ChainInitiationObserver#onMessage`; records the server messages that are not SOAP messages and carry an HTTP method (`org.apache.cxf.request.method`). Any other message is left to the Probe `CXF_SOAP_SERVICE` of the group `soap`, or ignored. CXF reads no trace headers: with `tracer.distributed = yes` the CXF server Span stays in the Trace of the Span around it, on a servlet container the servlet's Span, which continues the request's trace context.
- Probe `JERSEY_RESOURCE` (Module `libs/jersey`): hooks `org.glassfish.jersey.server.model.ResourceMethodInvoker#apply(RequestProcessingContext)`, once for every request that matched a resource method; sets `code.function.name` (resource class and method, for example `com.example.Items.item`) and `http.route` (the Jersey base path, which is the servlet mapping such as `/jersey/`, and the matched path templates, for example `/jersey/items/{id}`) on the `http` server Span of the servlet container. It begins no Span of its own and counts nothing itself. A request that Jersey does not match (404) has no route and is counted under `(unmatched)`; an exception mapped to a response is not an error of its own, the status of the response decides.

## Trace Types and attributes

- Jersey adds no Span: `code.function.name` and `http.route` are attributes of the `http` server Span of the Probe Group `http.server`, whose attributes are described there.
- Apache CXF: Trace Type `http`; technology attribute `span.kind` (`SERVER`); attributes `url.full`, `url.query` (the query string without the question mark) and `http.request.method`. Names are described in `install/common/names.md`.

## Metrics

- Metric `jaxrs.server.request.duration` (Apache CXF only; Jersey requests are in `http.server.request.duration`; seconds, per HTTP method): Prometheus `jaxrs_server_request_duration_seconds` with labels `http_request_method` (and `error_type` for failed requests); Zabbix keys `jaxrs.server.calls[{#METHOD}]`, `jaxrs.server.errors`, `jaxrs.server.time`, `jaxrs.server.max`, `jaxrs.server.avg1`, `jaxrs.server.avg5`, `jaxrs.server.avg15`, `jaxrs.server.threads` and `jaxrs.server.discovery`, LLD macro `{#METHOD}`. `jaxrs.server.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_jaxrs.yaml`; templates `Zorka jaxrs` and `Zorka jaxrs active`; items and discovery of the calls, errors and times of REST requests by HTTP method.

## Limits

- Jersey adds nothing where the container does not open an `http` server Span (Jersey on the JDK HTTP server, Netty or Grizzly without a servlet container): there is no Span of its own any more. The route carries the servlet context path when it is not empty (it is empty in Spring Boot by default). The `rest.*` options and `jaxrs.server.request.duration` no longer affect Jersey.
- Not covered: REST frameworks other than CXF and Jersey (Spring MVC controllers are described with the Spring pages), and the content of request and reply messages. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
