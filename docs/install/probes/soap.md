---
layout: docs
title: "Probe Group soap"
short: "soap"
comment: "SOAP web services: CXF, Axis2 and Spring WS"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 80
---

The Probe Group `soap` traces and counts SOAP web service calls, on the server side and in the CXF client. Spring WS
endpoints add their SOAP operation to the `http` server Span of the servlet container, and a Spring WS
`WebServiceTemplate` call is the `http` client Span of the SOAP call. Due to the variety of web service frameworks
there is no single Module for all of them: Modules of specific frameworks are created automatically by their Module
Triggers (see [Built-in Modules](../common/modules.md)), or listed in `modules`, for example
`modules = init, apache/tomcat, apache/axis2`. Module `soap` reads the `soap.*` options; it has no Module Trigger and
is created by the Modules of the frameworks.

## Key and default

- Key `soap.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `soap.instrument = no` the Probes `CXF_SOAP_SERVICE`, `CXF_WS_CLIENT`, `AXIS2_SERVER_INVOKE`, `SPRING_WS_ENDPOINT`, `SPRING_WS_CLIENT` and `SPRING_WS_CLIENT_MARSHAL` are not registered and the metric they feed is not exported.
- Data options: `soap.stats` (keep statistics, default yes), `soap.trace` (trace SOAP calls, default `tracer`; it traces the REST calls of CXF too), `soap.trace.time` (minimum call time of a trace, default `tracer.min.trace.time`), `soap.fetch.xml.in` (capture the incoming XML in Axis 2, default `soap.fetch.xml`) and `soap.fetch.xml` (default yes), and `cxf.stats` (statistics of Apache CXF, default yes). The keys `soap.stats.mbean` and `cxf.stats.mbean` are obsolete and ignored: SOAP statistics are the metric `soap.server.request.duration`.
- The data options above apply to Apache CXF and Axis 2 only. Spring WS reads none of the `soap.*` options: its Probes follow `soap.instrument` only, its client Span follows `http.trace` (Probe Group [http.client](http.client.md)), and it feeds `soap.server.request.duration` whenever the group is on.

## Libraries and Boot lines

- Library Apache CXF (Module `apache/cxf`, Module Trigger `org.apache.cxf`), see [CXF](../libs/cxf.md): CXF 3 and older keep the WSDL operation of a message under the key `javax.xml.ws.wsdl.operation`, CXF 4 under `jakarta.xml.ws.wsdl.operation`; the Probe reads both. The hooked classes have the same names in both.
- Library Apache Axis 2 (Module `apache/axis2`, Module Trigger `org.apache.axis2`): server only, incoming messages only.
- Library Spring WS 4.0 to 5.1 (Module `libs/springws`, Module Trigger `org.springframework.ws`): Spring WS 4.0 managed by the Boot lines 3.0 to 3.4, 4.1 by 3.5, 5.0 by 4.0 and 4.1, 5.1 by 4.2; the e2e stack `web-servlet` (Tomcat, Jetty, and Undertow on 3.x) runs an endpoint and a `WebServiceTemplate` client. The hooked classes (`org.springframework.ws.*`) have the same names in every version, so one Probe serves all of them.
- Apache CXF and Axis 2 are not managed by any Boot line; no e2e stack.

## Probes

- Probe `CXF_SOAP_SERVICE` (Module `apache/cxf`): hooks `org.apache.cxf.transport.ChainInitiationObserver#onMessage`; records the server messages of the class `org.apache.cxf.binding.soap.SoapMessage`, with the WSDL operation as the method. The REST messages are left to the Probe `CXF_REST_SERVICE` of the group `jaxrs`. CXF reads no trace headers: with `tracer.distributed = yes` the CXF server Span stays in the Trace of the Span around it, on a servlet container the servlet's Span, which continues the request's trace context.
- Probe `CXF_WS_CLIENT` (Module `apache/cxf`): hooks `org.apache.cxf.jaxws.JaxWsClientProxy#invoke`; records the calls of web service clients and passes the trace context on.
- Probe `AXIS2_SERVER_INVOKE` (Module `apache/axis2`): hooks `org.apache.axis2.engine.AxisEngine#receive`; records the incoming message with its service, operation, SOAP action and, with `soap.fetch.xml.in`, its envelope.
- Probe `SPRING_WS_ENDPOINT` (Module `libs/springws`): hooks `invoke` of every implementation of `org.springframework.ws.server.EndpointAdapter`, once per request that reached an endpoint (argument unmarshalling, the endpoint method and response marshalling); sets `rpc.service` and `rpc.method` on the `http` server Span of the servlet container, and `error.type` (the class of the exception) when the endpoint throws. For an `@Endpoint` method (`MethodEndpoint`) the service is the class that declares the method, never a proxy class, and the method is its name; any other endpoint gives its class name and `invoke`. The operation is taken from the endpoint, never from the SOAP message. It begins no Span of its own.
- Probe `SPRING_WS_CLIENT` (Module `libs/springws`): hooks `org.springframework.ws.client.core.WebServiceTemplate#sendAndReceive(String, WebServiceMessageCallback, WebServiceMessageExtractor)`, which every public `WebServiceTemplate` call ends in; opens the `http` client Span of the call for `http` and `https` URIs.
- Probe `SPRING_WS_CLIENT_MARSHAL` (Module `libs/springws`): hooks `WebServiceTemplate#marshalSendAndReceive(String, Object, WebServiceMessageCallback)`, which every `marshalSendAndReceive` ends in; as `SPRING_WS_CLIENT`, and adds `rpc.method`, the simple class name of the request payload (for example `EchoRequest`).
- Nesting: the outermost of `marshalSendAndReceive` and `sendAndReceive` opens the one client Span of a SOAP call (re-entry guard `http.client`); the message sender's HTTP client beneath (`HttpURLConnection`, the JDK `HttpClient`, Apache HttpClient 4 or 5) adds no Span: it adds the response status and network attributes and injects the trace context into the request headers, in every attempt (except HttpClient 5's `HttpClients.createMinimal()`, which gives neither status nor trace context here, see the Limits of [http.client](http.client.md)). A Spring `ClientHttpRequest` in between adds nothing (it is skipped inside the SOAP client Span).

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`SERVER`, `CLIENT` for `CXF_WS_CLIENT`); attributes `rpc.service`, `rpc.method`, `url.full`, `http.request.method` (CXF server), `soap.action` and `soap.request.envelope` (Axis 2). Names are described in `install/common/names.md`.
- Spring WS server: no Span of its own; `rpc.service`, `rpc.method` and, for an endpoint that throws, `error.type` are attributes of the `http` server Span of the Probe Group `http.server`. A fault answers HTTP 500.
- Spring WS client: Trace Type `http`, `span.kind` `CLIENT`; attributes `url.full`, `server.address`, `server.port` (from the URI), `http.request.method` (`POST`), `rpc.method` (`marshalSendAndReceive` only), and those its HTTP client adds (`http.response.status_code`); an exception out of the call (for example `SoapFaultClientException`) sets `error.type` to its class name and marks the Span as an error. The call is counted by `http.client.request.duration` of the Probe Group `http.client`.

## Metrics

- Metric `soap.server.request.duration` (seconds, per service and method; Spring WS feeds it with the `rpc.service` and `rpc.method` of the endpoint, one call per `EndpointAdapter.invoke`, also without a server Span): Prometheus `soap_server_request_duration_seconds` with labels `rpc_service`, `rpc_method` (and `error_type` for failed calls); Zabbix keys `soap.server.calls[{#SERVICE},{#METHOD}]`, `soap.server.errors`, `soap.server.time`, `soap.server.max`, `soap.server.avg1`, `soap.server.avg5`, `soap.server.avg15`, `soap.server.threads` and `soap.server.discovery`, LLD macros `{#SERVICE}`, `{#METHOD}`. The key `soap.discovery` is gone; use `soap.server.discovery`. `soap.server.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_soap.yaml`; templates `Zorka soap` and `Zorka soap active`; items and discovery of the calls, errors and times of SOAP services (CXF, Axis 2 and Spring WS endpoints alike).

## Limits

- Spring WS: the SOAP message (payload, SOAP action, envelope, attachments, fault strings) is never read. A client call through `sendSourceAndReceive*` or any `sendAndReceive` variant (with a response extractor or callbacks) has no request payload object, so its Span has no `rpc.method`. Calls over JMS, mail or XMPP URIs open no Span (they stay plain Method Calls); on the server such a request has no `http` server Span, so only the metric is fed. There is no SOAP client metric, and Spring WS's own Micrometer observation and interceptors are left untouched.
- Not covered: Axis 2 clients and replies, the XML of CXF messages (the capture of the old script is not ported), and WS-Security headers. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
