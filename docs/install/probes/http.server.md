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
`servers/undertow`, `servers/wls`, `servers/grizzly`), `libs/spring5` and `http/spring-mvc` create; Module `http` is itself created by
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

- Servlet API `javax.servlet` up to 4.0 and `jakarta.servlet` from 5.0 (Probe `SERVLET_HTTP` serves both). Tomcat (embedded or standalone), Jetty with the `org.eclipse.jetty.servlet` handler, Undertow, Spring Web MVC (`spring-webmvc`) from 5.x, Oracle WebLogic and Grizzly (GlassFish).
- Boot lines: the servlet API, `tomcat-embed-core`, `jetty-servlet`, `undertow-core` and `spring-webmvc` are managed by every Boot line. WebLogic and Grizzly are not managed by any Boot line; no e2e stack.

## Probes

- Probe `SERVLET_HTTP` (Module `http`): hooks `javax.servlet.Servlet#service` and `jakarta.servlet.Servlet#service` of every servlet; begins the request when no container Probe did.
- Probe `CATALINA_HTTP` (Module `apache/catalina`): hooks `org.apache.catalina.core.StandardEngineValve#invoke`; begins the request of Tomcat and records cookies, parameters and response headers when switched on.
- Probe `JETTY_HTTP` (Module `servers/jetty`): hooks `org.eclipse.jetty.servlet.ServletHandler#doHandle`; begins the request of Jetty.
- Probe `UNDERTOW_HTTP_2` (Module `servers/undertow`): hooks `io.undertow.server.Connectors#executeRootHandler`; begins the request of Undertow from its exchange.
- Probe `SPRING_MVC_HANDLER` (Module `http/spring-mvc`): hooks `org.springframework.web.servlet.DispatcherServlet#getHandler`; records the route (`http.route`) and, for an annotated controller method, `code.function.name` (`<controller class>.<method>`). Not a begin point: it runs inside the request's server Span. It records no arguments and no result.
- Probe `SPRING_MVC_EXCEPTION` (Module `http/spring-mvc`): hooks `DispatcherServlet#processHandlerException`; marks the request as failed (`error.type` is the exception class) when the exception is resolved into a status of 500 or more, or when no resolver resolves it and `DispatcherServlet` rethrows it. An exception resolved into a status below 500 (a `409` answered by an `@ExceptionHandler`) records no `error.type`.
- Probe `SPRING_MVC_RENDER` (Module `http/spring-mvc`): hooks `DispatcherServlet#render`; records `spring.mvc.view.name` and `spring.mvc.view.render_duration`. It reads no model value and no rendered output.
- Probe `WLS_HTTP` (Module `servers/wls`) and Probe `GRIZZLY_HTTP` (Module `servers/grizzly`): count the requests of WebLogic and Grizzly in the metrics of the group, with route `(unmatched)`.

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`SERVER`); attributes `http.request.method`, `url.path` (the path, never the query), `url.scheme`, `server.address`, `server.port`, `client.address`, `network.protocol.version`, `user_agent.original`, `http.request.body.size` (when the request declares a length), `http.response.status_code`, `http.route` (when a framework Module sets the route template, for example Spring MVC), `enduser.id` (the authenticated user), `error.type` and `exception.message` (a failed request), `servlet.info` (a servlet that no container Probe begun). With capture switched on: `http.request.header.<key>`, `http.response.header.<key>`, `http.request.param.<key>`, `http.request.cookie.<key>`, `http.response.cookie.<key>`. Names are described in `install/common/names.md`.
- Other Modules add to the server Span through Module `http`: an attribute, the route and a handled error, from the request thread or, after the request was registered under a key, from any thread. The request ends once, at its terminal event, whichever thread reports it.

## Spring MVC

Module `http/spring-mvc` (Module Trigger `org.springframework.web.servlet`) adds the Spring MVC data to the server Span of the request. It has no Span, metric or Zabbix family of its own: the route is the label of `http.server.request.duration`, which replaces the former `spring.handler.duration`, and the Spring `spring` Span of the handler is gone. One registration serves Spring Framework 5.3 (`javax.servlet`) and 6.0 to 7.1 (`jakarta.servlet`).

- `http.route`: the pattern Spring matched, without the context path (`/mvc/items/{id}`); the static-resource catch-all `/**` counts as a match. Only the first (`REQUEST`) dispatch of a request sets it: a forward, an include, an `/error` dispatch or an asynchronous dispatch never replaces the route or the handler. A request that no mapping matched (including requests that never reach `DispatcherServlet`) has no `http.route` and is counted with the route `(unmatched)`, so URLs with ids never become series.
- `code.function.name`: `<controller class>.<method>` of the handler method, set with the route. Functional endpoints (`RouterFunction`) and `HttpRequestHandler`s have a route but no `code.function.name`.
- `error.type`: follows the OpenTelemetry HTTP rules. An exception resolved into a 4xx response records none; a resolved 5xx and an unresolved exception record the exception class. The request still ends in exactly one terminal event, with the status the application sent.
- `spring.mvc.view.name`: the view of the response: its name (`mvc/greeting`), `redirect` or `forward` for a name that starts with `redirect:` or `forward:` (the rest can carry URLs, ids and query strings), or the simple class name of a `View` object that has no name. `spring.mvc.view.render_duration`: seconds spent in `DispatcherServlet.render`, view resolution included. The view is recorded in every dispatch type; a later render (an error view) overwrites the earlier one.

## Metrics

- Metric `http.server.request.duration` (seconds, per request): Prometheus `http_server_request_duration_seconds` with labels `http_request_method`, `http_route` and `http_response_status_code` (and `error_type` for failed requests); a request without a route has route `(unmatched)`. Zabbix keys `http.server.calls[{#METHOD},{#ROUTE},{#STATUS_CODE}]`, `http.server.errors`, `http.server.time`, `http.server.max`, `http.server.avg1`, `http.server.avg5`, `http.server.avg15`, `http.server.threads` and `http.server.discovery`, LLD macros `{#METHOD}`, `{#ROUTE}`, `{#STATUS_CODE}`; missing arguments sum all series. `http.server.threads` is not measured for this group and reads 0: the requests in progress are `http.server.active_requests`.
- Metric `http.server.active_requests` (requests in progress): Prometheus `http_server_active_requests`; Zabbix key `http.server.active_requests.value[]`.
- Metric `zorka.tag.duration` (seconds, only with `http.tags`): Prometheus `zorka_tag_duration_seconds` with labels `zorka_tag_group` (`http`) and `zorka_tag`; Zabbix keys `zorka.tag.calls[{#GROUP},{#TAG}]` and the other `zorka.tag` keys.

## Template

- File `templates/zabbix7/zorka_http_server.yaml`; templates `Zorka http.server` and `Zorka http.server active`; items of the calls, errors and times of all requests, peak threads (reads 0, see Metrics), the requests in progress, and discovery of the series by method, route and status code.

## Limits

- Spring MVC: the render Probe does not depend on the template engine, but only Thymeleaf is tested; handler arguments, results and a per-handler metric are not recorded.
- Not covered: request and response bodies; the query string (never recorded); reactive servers (WebFlux on Netty) and asynchronous servlet requests that end on another thread, which later Modules add through the same request state. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
