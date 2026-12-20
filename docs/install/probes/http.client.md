---
layout: docs
title: "Probe Group http.client"
short: "http.client"
comment: "Spring RestTemplate and RestClient, Apache HttpClient, HttpURLConnection and the JDK HttpClient"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 30
---

The Probe Group `http.client` traces and counts the HTTP requests a JVM sends, and passes the trace context to the
server in the request headers. A request made through a high-level client that calls a lower-level one has one
client Span and one call in `http.client.request.duration`: the outer client (for example Spring's `RestTemplate`)
begins it, and each call of the wire client inside it (an HTTP library sending the bytes) counts as one attempt.
A client whose request ends on another thread (the JDK `HttpClient`'s `sendAsync`, an `HttpURLConnection` read
after the call that opened it) has an Async Span under the request object, ended once. Its settings are read by
Module `http`, which `http/spring-client`, `http/jdk-client` and `apache/httpclient` create.

## Key and default

- Key `http.client.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `http.client.instrument = no` no Probe of the group is registered and the metric `http.client.request.duration` is not exported to Prometheus or Zabbix.
- Data options, shared with `http.server`: `http.stats` (keep the metric, default yes), `http.trace` (trace requests, default `tracer`), `http.trace.time` (minimum time of a traced request, default `tracer.min.trace.time`), `http.headers` with `http.headers.include` (header names to record, default none; `authorization`, `proxy-authorization`, `cookie` and `set-cookie` never). The trace context headers are written whatever these settings say; a header the application set itself (`traceparent`, `b3`, `X-B3-TraceId`, `uber-trace-id`) is never overwritten, and its context is recorded as a link of the Span.
- Replaces the obsolete keys `spring.http.client` and `jvm.httpclient.trace` (use `http.client.instrument`), and `spring.http.client.trace`, `spring.http.client.trace.time`, `apache.httpclient.trace` and `apache.httpclient.trace.time` (use `http.trace` and `http.trace.time`): the agent logs one warning for each key that is set and ignores it.

## Libraries and Boot lines

- Spring Web 5.3 and Framework 6.0–7.1: `RestTemplate` (deprecated in 7.1) and `RestClient` (Framework 6.1+), through every `ClientHttpRequest` (the Simple, JDK, Apache, Jetty, Reactor and OkHttp factories and the intercepting and buffering wrappers).
- The JDK's `HttpURLConnection` (http and https) on Java 8 to 25, and the JDK `java.net.http.HttpClient` (`send`, `sendAsync`) on Java 11 to 25.
- Apache HttpClient 4.x and commons-httpclient 3.x.
- Boot lines: `spring-web` and the JDK on every Boot line; Apache HttpClient 4.x is managed on Boot 3.0 only; commons-httpclient 3 is not managed by any Boot line (no e2e stack).

## Probes

- Probe `SPRING_WEB_HTTP_CLIENT` (Module `http/spring-client`, Module Trigger `org.springframework.http.client.`): hooks `execute()` of every `org.springframework.http.client.ClientHttpRequest`; an outer client: begins the client Span, writes the trace context into the request headers (`getFirst` and `set` only, so Framework 7's `HttpHeaders` work), and records status and headers (when listed) without I/O: a `SimpleClientHttpResponse` is never asked, its status comes from the `HttpURLConnection` Probes. Wrappers and the factory's wire client are inner calls of the same request.
- Probes `JDK_HUC_BEGIN`, `JDK_HUC_INPUT`, `JDK_HUC_REDIRECT` and `JDK_HUC_DISCONNECT` (Module `http/jdk-client`, Module Triggers `sun.net.www.protocol.http.HttpURLConnection` and `sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection`; the https class is a subclass of the http one and is loaded after it, so an https-only application needs its own Trigger to get the https `connect` hook): hook `connect`, `getOutputStream`, `getInputStream` (the outermost call only), `followRedirect0` and `disconnect` of `sun.net.www.protocol.http.HttpURLConnection`, and `connect` of `sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection` (https overrides it). One Async Span per connection, begun by the first of `connect`, `getOutputStream`, `getInputStream` (which writes the trace context with `setRequestProperty`), ended when the outermost `getInputStream` returns or throws, or at `disconnect`; the status is the connection's `responseCode` (a `FileNotFoundException` for a status from 400 is that status, not an exception); each followed redirect is a resend. Inside an outer client (Spring's Simple factory) the connection belongs to the outer request: it adds status and resends to it and opens no Span, also when it is read after the outer call returned.
- Probes `JDK_HTTP_CLIENT_SEND`, `JDK_HTTP_CLIENT_BEGIN`, `JDK_HTTP_CLIENT_INJECT`, `JDK_HTTP_CLIENT_FILTERS`, `JDK_HTTP_CLIENT_RESPONSE` and `JDK_HTTP_CLIENT_FAIL` (Module `http/jdk-client`, Module Trigger `jdk.internal.net.http.HttpClientImpl`): `send` of every `java.net.http.HttpClient` is a wire client (its own Span, or inner under Spring's JDK factory); `sendAsync` is an Async Span begun at `jdk.internal.net.http.MultiExchange#responseAsync` and ended by the final `HttpResponseImpl` or by `MultiExchange#getExceptionalCF`; the trace context goes into each attempt's request (`MultiExchange#requestFilters`, `HttpRequestImpl#setSystemHeader`), redirects included; `network.protocol.version` and the redirects (the `previousResponse()` chain) come from the response.
- Probe `APACHE_HTTPCLIENT_4_DO_EXECUTE` (Module `apache/httpclient`): hooks `doExecute` of the Apache HttpClient 4.x clients; records the request with its own Span and writes the trace context.
- Probe `APACHE_HTTPCLIENT3_EXECUTE` (Module `apache/httpclient`): hooks `org.apache.commons.httpclient.HttpClient#executeMethod`; records the request with its own Span and writes the trace context.
- On Java 9+ the agent opens `java.base/java.net` and `java.net.http/jdk.internal.net.http` to itself at start (one `ZORKA: opened …` line each on standard output): the JDK Probes read `responseCode`, `MultiExchange.request`, `Exchange.multi` and call `setSystemHeader` by reflection. A line `ZORKA: cannot open …` means those values are missing: no `HttpURLConnection` status and no trace context in JDK `HttpClient` requests.

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`CLIENT`); attributes `http.request.method`, `url.full` (without user name, password, query and fragment), `server.address`, `server.port`, `http.response.status_code`, `http.request.resend_count` (attempts after the first one of an outer request, plus redirects followed inside one call), `network.protocol.version` (JDK `HttpClient`: `1.1`, `2`), `error.type` (the exception class, or the status code from 400) and `exception.message`; `http.response.reason_phrase` (Apache HttpClient); with capture switched on `http.request.header.<key>` and `http.response.header.<key>`. Names are described in `install/common/names.md`.
- Other Modules declare their own client methods as outer or wire begin points through Module `http`; an outer client whose method holds no request headers lets each wire attempt write the trace context, with the outer client Span as parent.

## Metrics

- Metric `http.client.request.duration` (seconds, per request): Prometheus `http_client_request_duration_seconds` with labels `http_request_method`, `server_address` and `http_response_status_code` (and `error_type` for failed requests); Zabbix keys `http.client.calls[{#METHOD},{#ADDRESS},{#STATUS_CODE}]`, `http.client.errors`, `http.client.time`, `http.client.max`, `http.client.avg1`, `http.client.avg5`, `http.client.avg15`, `http.client.threads` and `http.client.discovery`, LLD macros `{#METHOD}`, `{#ADDRESS}`, `{#STATUS_CODE}`; missing arguments sum all series. `http.client.threads` is not measured for this group and reads 0.
- Only outer and wire begin points and Async Spans record the metric, once per request: `SPRING_WEB_HTTP_CLIENT`, the `HttpURLConnection` and JDK `HttpClient` Probes do; the Apache HttpClient Probes (`APACHE_HTTPCLIENT_4_DO_EXECUTE`, `APACHE_HTTPCLIENT3_EXECUTE`) record no call yet, so an application using only Apache HttpClient gets client Spans but no `http.client.request.duration` calls. A request whose Async Span expires (`tracer.async.timeout`) records no call.

## Template

- File `templates/zabbix7/zorka_http_client.yaml`; templates `Zorka http.client` and `Zorka http.client active`; items of the calls, errors and times of all client requests, peak threads (reads 0, see Metrics), and discovery of the series by method, server address and status code.

## Limits

- Not covered: request and response bodies; the query string (never recorded); Apache HttpClient 5, Spring `WebClient`, OkHttp and other clients, which later Modules add as outer or wire begin points. The Apache HttpClient Probes still begin a Span of their own under an outer client. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
- Spring's Simple factory with a request body (`POST`, `PUT`): `execute()` returns once the body is sent, before the response, so the Span has no status and ends before the response is read (the metric call has no status label); the connection belongs to that request, so no second Span follows.
- JDK `HttpClient`: retries inside the client (a refused connection retried, a `GOAWAY` on HTTP/2) are not counted as resends, only redirects are; a body that fails after the headers, and a `204` with a body, end the `sendAsync` Span only at `tracer.async.timeout` (no metric call); on JDK 11, `cancel(true)` on the returned future does not reach the request, which ends when it really completes.
- `HttpURLConnection`: a connection that is never read nor disconnected ends at `tracer.async.timeout` without a metric call.
