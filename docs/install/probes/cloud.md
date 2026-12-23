---
layout: docs
title: "Probe Group cloud"
short: "cloud"
comment: "Spring Cloud: OpenFeign clients"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 17
---

The Probe Group `cloud` covers Spring Cloud libraries. Module `spring/cloud` registers it and creates `http`; its Module
Triggers are `feign` and `org.springframework.cloud.openfeign`, so it is created when the application loads one of these
libraries (or list it in `modules`).

OpenFeign: every call of a Feign client is one `http` client Span that names the Feign interface and method. The HTTP
client beneath sends the trace context and adds its attempts to that Span instead of opening a second one.

## Key and default

- Key `cloud.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `cloud.instrument = no` no Probe of the group is registered, and a Feign call is an ordinary client Span of the HTTP client beneath it, see [http.client](http.client.md).
- The client Span and its metric follow the settings `http.trace`, `http.trace.time` and `http.stats` of [http.client](http.client.md). The group has no data options and no obsolete keys.

## Libraries and Boot lines

- OpenFeign: Spring Cloud OpenFeign 4.0.6 to 5.1.1 with feign-core 12.5 to 13.17, paired with every Boot line by the version table: Boot 3.0 and 3.1 with 4.0.6 (feign-core 12.5), 3.2 and 3.3 with 4.1.5 (13.5), 3.4 with 4.2.3 (13.5), 3.5 with 4.3.3 (13.6.1), 4.0 and 4.1 with 5.0.4 (13.6.1), 4.2 with 5.1.1 (13.17). The hooked method is the same on all of them and has no `javax` or `jakarta` type. Feign without Spring Cloud is traced too.
- The e2e stack `integration` calls Feign's default client (`HttpURLConnection`) and its Apache HttpClient 5 client.

## Probes

- Probe `FEIGN_CLIENT`: hooks `feign.Client#execute(Request, Request.Options)` in every implementing class: Feign's default client, its Apache HttpClient, OkHttp and JDK clients, Spring Cloud's LoadBalancer clients and the application's own. It records method, URL, status and error of the call and the Feign interface method.
- It is an outer client begin point of [http.client](http.client.md) (re-entry guard `http.client`): a client around another one (LoadBalancer, a decorator) and the HTTP client beneath give one Span and one count. Feign's request holds no headers the agent could write, so the HTTP client beneath writes the trace context, on every attempt, with the Feign Span as parent: the default client into its `HttpURLConnection`, the HttpClient 5 client into the request of each hop. A trace header the application set itself, for example in a `RequestInterceptor`, is kept.

## Trace Types and attributes

- OpenFeign: Trace Type `http`, `span.kind` `CLIENT`, with the client attributes of [http.client](http.client.md): `http.request.method`, `url.full` (without user info and query), `server.address`, `server.port`, `http.response.status_code`, `http.request.resend_count` (redirects and retries of the HTTP client beneath), `error.type` (the exception class, or the status from 400 up).
- `code.function.name`: the Feign interface and method, `<interface>.<method>` with the full class name, for example `com.example.UserApi.find`. The interface is the one the client was built for, also when the method is inherited. It is absent for a request the application built by hand and gave to a `feign.Client`.

## Metrics

- The group has no metric of its own. A Feign call counts once in `http.client.request.duration`: Prometheus `http_client_request_duration_seconds` with labels `http_request_method`, `server_address`, `http_response_status_code`; the Zabbix keys (`http.client.calls` and the rest of the family) and their LLD macros are described in [http.client](http.client.md).

## Template

- The group has no Zabbix template of its own yet; the calls show in `templates/zabbix7/zorka_http_client.yaml`.

## Limits

- OpenFeign: Feign's `Retryer` calls the client again for each retry, so every retry is a client Span and a count of its own. Spring Cloud's default never retries.
- With Spring Cloud LoadBalancer the Span belongs to the client in front of it: `url.full` and `server.address` show the logical service name, not the chosen instance. When no instance is available, the LoadBalancer client answers `503` itself: that is a client Span and a failed call although nothing was sent.
- Asynchronous Feign is not covered: `AsyncFeign` and `feign.AsyncClient`, reactive Feign clients. The HTTP client beneath may trace such a request on its own.
- Over an HTTP client the agent does not see, the Span is complete but no trace context is sent.
- Request and response bodies are never recorded; Feign's own Micrometer support is neither used nor changed.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
