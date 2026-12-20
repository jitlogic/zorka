---
layout: docs
title: "Probe Group http.server"
short: "http.server"
comment: "servlet containers, Tomcat, Jetty, Undertow, Spring MVC, WebLogic and Grizzly"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 40
---

The Probe Group `http.server` traces and counts the HTTP requests a JVM serves. Each request has one server Span and
one call in `http.server.request.duration`, however many begin points it passes: a request that enters through the
Tomcat engine valve and then reaches a servlet is begun by the valve, and the servlet's Probe runs as an inner call
of it. Its settings are read by Module `http`, which the container Modules (`apache/catalina`, `servers/jetty`,
`servers/undertow`, `servers/wls`, `servers/grizzly`) and `libs/spring5` create; Module `http` is itself created by
its Module Triggers `javax.servlet` and `jakarta.servlet`.

## Key and default

- Key `http.server.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `http.server.instrument = no` no Probe of the group is registered and the metrics `http.server.request.duration` and `http.server.active_requests` are not exported to Prometheus or Zabbix.
- Statistics: `http.stats` (keep the metrics, default yes), `http.error.codes` (status codes that count as errors, besides an exception; default none).
- Tracing: `http.trace` (trace requests, default `tracer`), `http.trace.time` (minimum time of a traced request, default `tracer.min.trace.time`), `http.trace.include` and `http.trace.exclude` (request paths, exact or regular expressions starting with `~`; an excluded request has no Span and no metric call; `http.trace.exclude` defaults to `/favicon.ico,/actuator/prometheus`), `http.redir.errors` (redirect targets, exact or `~` expressions, that mark the trace as an error).
- Header capture: `http.headers` (default no) together with `http.headers.include` (the header names to record, case-insensitive, exact or `~` expressions; empty records nothing). The headers `authorization`, `proxy-authorization`, `cookie` and `set-cookie` are never recorded, even when listed. `http.headers.iprefix` (default `http.request.header.`), `http.headers.oprefix` (default `http.response.header.`), `http.headers.maxlen` (default 256). The incoming trace context (`traceparent`, B3 and the other propagation headers) is read whatever these settings say.
- Parameters: `http.params` (default no), `http.params.include`, `http.params.exclude`, `http.params.prefix` (default `http.request.param.`), `http.param.maxlen` (default 256). Cookies: `http.cookies` (default no), `http.cookies.include`, `http.cookies.exclude`, `http.cookies.iprefix` (default `http.request.cookie.`), `http.cookies.oprefix` (default `http.response.cookie.`), `http.cookie.maxlen` (default 128).
- Tags: `http.tags` (count requests by tag, default no) with the classifiers `http.tags.0` (the default tag), `http.tags.N` and `http.tags.N.uri`; the keys `http.tags.N.desc` are obsolete.
- Replaces the obsolete keys `http.instrument.servlet`, `http.instrument.catalina`, `http.instrument.jetty`, `http.instrument.undertow`, `http.instrument.wls`, `http.instrument.grizzly`, `spring.instrument.all` and `spring.instrument.invocable.handler`: the agent logs one warning for each key that is set and ignores it; use `http.server.instrument`. The key `http.stats.congestion` is obsolete: requests in progress are the metric `http.server.active_requests`. The key `http.headers.exclude` is obsolete: list the wanted headers in `http.headers.include`. The key `http.stats.mbean` is obsolete: the statistics are the metric `http.server.request.duration`.

## Libraries and Boot lines

- Servlet API `javax.servlet` up to 4.0 and `jakarta.servlet` from 5.0 (Probe `SERVLET_HTTP` serves both). Tomcat (embedded or standalone), Jetty with the `org.eclipse.jetty.servlet` handler, Undertow, Spring Web from 5.x, Oracle WebLogic and Grizzly (GlassFish).
- Boot lines: the servlet API, `tomcat-embed-core`, `jetty-servlet`, `undertow-core` and `spring-web` are managed by every Boot line. WebLogic and Grizzly are not managed by any Boot line; no e2e stack.

## Probes

- Probe `SERVLET_HTTP` (Module `http`): hooks `javax.servlet.Servlet#service` and `jakarta.servlet.Servlet#service` of every servlet; begins the request when no container Probe did.
- Probe `CATALINA_HTTP` (Module `apache/catalina`): hooks `org.apache.catalina.core.StandardEngineValve#invoke`; begins the request of Tomcat and records cookies, parameters and response headers when switched on.
- Probe `JETTY_HTTP` (Module `servers/jetty`): hooks `org.eclipse.jetty.servlet.ServletHandler#doHandle`; begins the request of Jetty.
- Probe `UNDERTOW_HTTP_2` (Module `servers/undertow`): hooks `io.undertow.server.Connectors#executeRootHandler`; begins the request of Undertow from its exchange.
- Probe `SPRING_WEB_INVOCABLE_HANDLER` (Module `libs/spring5`): hooks `org.springframework.web.method.support.InvocableHandlerMethod#doInvoke`; records the handler method (`code.function.name`) and counts it in `spring.handler.duration`; it records no arguments and no result.
- Probe `WLS_HTTP` (Module `servers/wls`) and Probe `GRIZZLY_HTTP` (Module `servers/grizzly`): count the requests of WebLogic and Grizzly in the metrics of the group, with route `(unmatched)`.

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`SERVER`); attributes `http.request.method`, `url.path` (the path, never the query), `url.scheme`, `server.address`, `server.port`, `client.address`, `network.protocol.version`, `user_agent.original`, `http.request.body.size` (when the request declares a length), `http.response.status_code`, `http.route` (when a framework Module sets the route template), `enduser.id` (the authenticated user), `error.type` and `exception.message` (a failed request), `servlet.info` (a servlet that no container Probe begun). With capture switched on: `http.request.header.<key>`, `http.response.header.<key>`, `http.request.param.<key>`, `http.request.cookie.<key>`, `http.response.cookie.<key>`. Names are described in `install/common/names.md`.
- Other Modules add to the server Span through Module `http`: an attribute, the route and a handled error, from the request thread or, after the request was registered under a key, from any thread. The request ends once, at its terminal event, whichever thread reports it.

## Metrics

- Metric `http.server.request.duration` (seconds, per request): Prometheus `http_server_request_duration_seconds` with labels `http_request_method`, `http_route` and `http_response_status_code` (and `error_type` for failed requests); a request without a route has route `(unmatched)`. Zabbix keys `http.server.calls[{#METHOD},{#ROUTE},{#STATUS_CODE}]`, `http.server.errors`, `http.server.time`, `http.server.max`, `http.server.avg1`, `http.server.avg5`, `http.server.avg15`, `http.server.threads` and `http.server.discovery`, LLD macros `{#METHOD}`, `{#ROUTE}`, `{#STATUS_CODE}`; missing arguments sum all series. `http.server.threads` is not measured for this group and reads 0: the requests in progress are `http.server.active_requests`.
- Metric `http.server.active_requests` (requests in progress): Prometheus `http_server_active_requests`; Zabbix key `http.server.active_requests.value[]`.
- Metric `zorka.tag.duration` (seconds, only with `http.tags`): Prometheus `zorka_tag_duration_seconds` with labels `zorka_tag_group` (`http`) and `zorka_tag`; Zabbix keys `zorka.tag.calls[{#GROUP},{#TAG}]` and the other `zorka.tag` keys.

## Template

- File `templates/zabbix7/zorka_http_server.yaml`; templates `Zorka http.server` and `Zorka http.server active`; items of the calls, errors and times of all requests, peak threads (reads 0, see Metrics), the requests in progress, and discovery of the series by method, route and status code.

## Limits

- Not covered: request and response bodies; the query string (never recorded); reactive servers (WebFlux on Netty) and asynchronous servlet requests that end on another thread, which later Modules add through the same request state. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
