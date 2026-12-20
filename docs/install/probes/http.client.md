---
layout: docs
title: "Probe Group http.client"
short: "http.client"
comment: "Spring RestTemplate, Apache HttpClient and HttpURLConnection"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 30
---

The Probe Group `http.client` traces and counts the HTTP requests a JVM sends, and passes the trace context to the
server in the request headers. A request made through a high-level client that calls a lower-level one has one
client Span and one call in `http.client.request.duration`: the outer client (for example Spring's `RestTemplate`)
begins it, and each call of the wire client inside it (an HTTP library sending the bytes) counts as one attempt.
Its settings are read by Module `http`, which `libs/spring5` and `apache/httpclient` create; Module `jvm` joins the
group by name without creating `http`.

## Key and default

- Key `http.client.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `http.client.instrument = no` no Probe of the group is registered and the metric `http.client.request.duration` is not exported to Prometheus or Zabbix.
- Data options, shared with `http.server`: `http.stats` (keep the metric, default yes), `http.trace` (trace requests, default `tracer`), `http.trace.time` (minimum time of a traced request, default `tracer.min.trace.time`), `http.headers` with `http.headers.include` (header names to record, default none; `authorization`, `proxy-authorization`, `cookie` and `set-cookie` never). The trace context headers are written whatever these settings say; a header the application set itself (`traceparent`, `b3`, `X-B3-TraceId`, `uber-trace-id`) is never overwritten, and its context is recorded as a link of the Span.
- Replaces the obsolete keys `spring.http.client` and `jvm.httpclient.trace` (use `http.client.instrument`), and `spring.http.client.trace`, `spring.http.client.trace.time`, `apache.httpclient.trace` and `apache.httpclient.trace.time` (use `http.trace` and `http.trace.time`): the agent logs one warning for each key that is set and ignores it.

## Libraries and Boot lines

- Spring Web from 5.x (`RestTemplate` through `AbstractClientHttpRequest`), Apache HttpClient 4.x and commons-httpclient 3.x, and the `HttpURLConnection` of the JDK.
- Boot lines: `spring-web` and the JDK on every Boot line; Apache HttpClient 4.x is managed on Boot 3.0 only; commons-httpclient 3 is not managed by any Boot line (no e2e stack).

## Probes

- Probe `SPRING_WEB_HTTP_CLIENT` (Module `libs/spring5`): hooks `org.springframework.http.client.AbstractClientHttpRequest#execute`; an outer client: begins the client Span, writes the trace context into the request headers, and records status and headers (when listed).
- Probe `APACHE_HTTPCLIENT_4_DO_EXECUTE` (Module `apache/httpclient`): hooks `doExecute` of the Apache HttpClient 4.x clients; records the request with its own Span and writes the trace context.
- Probe `APACHE_HTTPCLIENT3_EXECUTE` (Module `apache/httpclient`): hooks `org.apache.commons.httpclient.HttpClient#executeMethod`; records the request with its own Span and writes the trace context.
- Probe `SUN_HTTP_CLIENT_CONNECT` (Module `jvm`): hooks `sun.net.www.protocol.http.HttpURLConnection#plainConnect0`; records the connection with its own Span and writes the trace context.

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`CLIENT`); attributes `http.request.method`, `url.full` (without user name, password, query and fragment), `server.address`, `server.port`, `http.response.status_code`, `http.request.resend_count` (attempts after the first one of an outer request), `error.type` (the exception class, or the status code from 400) and `exception.message`; `http.response.reason_phrase` (Apache HttpClient); with capture switched on `http.request.header.<key>` and `http.response.header.<key>`. Names are described in `install/common/names.md`.
- Other Modules declare their own client methods as outer or wire begin points through Module `http`; an outer client whose method holds no request headers lets each wire attempt write the trace context, with the outer client Span as parent.

## Metrics

- Metric `http.client.request.duration` (seconds, per request): Prometheus `http_client_request_duration_seconds` with labels `http_request_method`, `server_address` and `http_response_status_code` (and `error_type` for failed requests); Zabbix keys `http.client.calls[{#METHOD},{#ADDRESS},{#STATUS_CODE}]`, `http.client.errors`, `http.client.time`, `http.client.max`, `http.client.avg1`, `http.client.avg5`, `http.client.avg15`, `http.client.threads` and `http.client.discovery`, LLD macros `{#METHOD}`, `{#ADDRESS}`, `{#STATUS_CODE}`; missing arguments sum all series. `http.client.threads` is not measured for this group and reads 0.
- Only outer and wire begin points record the metric: Probe `SPRING_WEB_HTTP_CLIENT` does; the Apache HttpClient Probes (`APACHE_HTTPCLIENT_4_DO_EXECUTE`, `APACHE_HTTPCLIENT3_EXECUTE`) and `SUN_HTTP_CLIENT_CONNECT` record no call yet, so an application using only Apache HttpClient or `HttpURLConnection` gets client Spans but no `http.client.request.duration` calls.

## Template

- File `templates/zabbix7/zorka_http_client.yaml`; templates `Zorka http.client` and `Zorka http.client active`; items of the calls, errors and times of all client requests, peak threads (reads 0, see Metrics), and discovery of the series by method, server address and status code.

## Limits

- Not covered: request and response bodies; the query string (never recorded); Apache HttpClient 5, the JDK `HttpClient`, Spring `WebClient`, OkHttp and other clients, which later Modules add as outer or wire begin points. The Apache HttpClient and `HttpURLConnection` Probes still begin a Span of their own under an outer client. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
