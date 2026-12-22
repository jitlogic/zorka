---
layout: docs
title: "Probe Group http.server"
short: "http.server"
comment: "servlet containers, Tomcat, Jetty, Undertow, Spring MVC, Spring WebFlux on Reactor Netty, WebLogic and Grizzly"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 40
---

The Probe Group `http.server` traces and counts the HTTP requests a JVM serves. Each request has one server Span and
one call in `http.server.request.duration`, however many begin points it passes: a request that enters through the
Tomcat engine valve and then reaches a servlet is begun by the valve, and the servlet's Probe runs as an inner call
of it. Its settings are read by Module `http`, which the container Modules (`apache/catalina`, `servers/jetty`,
`servers/undertow`, `servers/wls`, `servers/grizzly`), `libs/spring5`, `http/spring-mvc` and `libs/webflux` create; Module `http` is
itself created by its Module Triggers `javax.servlet` and `jakarta.servlet`.

## Key and default

- Key `http.server.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `http.server.instrument = no` no Probe of the group is registered and the metrics `http.server.request.duration` and `http.server.active_requests` are not exported to Prometheus or Zabbix.
- Statistics: `http.stats` (keep the metrics, default yes), `http.error.codes` (status codes that count as errors, besides an exception; default none).
- Tracing: `http.trace` (trace requests, default `tracer`), `http.trace.time` (minimum time of a traced request, default `tracer.min.trace.time`), `http.trace.include` and `http.trace.exclude` (request paths, exact or regular expressions starting with `~`; an excluded request has no Span and no metric call; `http.trace.exclude` defaults to `/favicon.ico,/actuator/prometheus`), `http.redir.errors` (redirect targets, exact or `~` expressions, that mark the trace as an error).
- `http.stream.timeout` (milliseconds, default `86400000`, 24 hours; never less than `tracer.async.timeout`): how long an open streaming response is kept (see Streaming responses).
- Header capture: `http.headers` (default no) together with `http.headers.include` (the header names to record, case-insensitive, exact or `~` expressions; empty records nothing). The headers `authorization`, `proxy-authorization`, `cookie` and `set-cookie` are never recorded, even when listed. `http.headers.iprefix` (default `http.request.header.`), `http.headers.oprefix` (default `http.response.header.`), `http.headers.maxlen` (default 256). The incoming trace context (`traceparent`, B3 and the other propagation headers) is read whatever these settings say.
- Parameters: `http.params` (default no), `http.params.include`, `http.params.exclude`, `http.params.prefix` (default `http.request.param.`), `http.param.maxlen` (default 256). Cookies: `http.cookies` (default no), `http.cookies.include`, `http.cookies.exclude`, `http.cookies.iprefix` (default `http.request.cookie.`), `http.cookies.oprefix` (default `http.response.cookie.`), `http.cookie.maxlen` (default 128).
- Tags: `http.tags` (count requests by tag, default no) with the classifiers `http.tags.0` (the default tag), `http.tags.N` and `http.tags.N.uri`; the keys `http.tags.N.desc` are obsolete.
- Replaces the obsolete keys `http.instrument.servlet`, `http.instrument.catalina`, `http.instrument.jetty`, `http.instrument.undertow`, `http.instrument.wls`, `http.instrument.grizzly`, `spring.instrument.all` and `spring.instrument.invocable.handler`: the agent logs one warning for each key that is set and ignores it; use `http.server.instrument`. The key `http.stats.congestion` is obsolete: requests in progress are the metric `http.server.active_requests`. The key `http.headers.exclude` is obsolete: list the wanted headers in `http.headers.include`. The key `http.stats.mbean` is obsolete: the statistics are the metric `http.server.request.duration`.

## Libraries and Boot lines

- Servlet API `javax.servlet` up to 4.0 and `jakarta.servlet` from 5.0 (Probe `SERVLET_HTTP` serves both). Tomcat (embedded or standalone), Jetty with the `org.eclipse.jetty.servlet` handler (9 to 11) or the `org.eclipse.jetty.ee10.servlet` / `org.eclipse.jetty.ee11.servlet` handlers (12.0, 12.1), Undertow with `undertow-servlet`, Spring Web MVC (`spring-webmvc`) from 5.x, Oracle WebLogic and Grizzly (GlassFish).
- Spring WebFlux on Reactor Netty (Module `libs/webflux`): `spring-web` and `spring-webflux` 6.0 to 7.1, `reactor-netty-http` 1.1 to 1.4 (Netty 4.1 and 4.2), `reactor-core` 3.5 to 3.9.
- Boot lines: `spring-webflux`, `reactor-netty-http` and `reactor-core` are managed by every Boot line 3.0 to 4.2. The servlet API, `tomcat-embed-core`, `jetty-servlet` (3.0, 3.1), `jetty-ee10-servlet` (3.2 to 3.5), `jetty-ee11-servlet` (4.x), `undertow-core` with `undertow-servlet` (up to 3.5) and `spring-webmvc` are managed by the Boot lines. WebLogic and Grizzly are not managed by any Boot line; no e2e stack.

## Probes

- Probe `SERVLET_HTTP` (Module `http`): hooks `javax.servlet.Servlet#service` and `jakarta.servlet.Servlet#service` of every servlet; begins the request when no container Probe did.
- Probe `CATALINA_HTTP` (Module `apache/catalina`): hooks `org.apache.catalina.core.StandardEngineValve#invoke`; begins the request of Tomcat and records cookies, parameters and response headers when switched on. Probes `CATALINA_ASYNC_END`, `CATALINA_ASYNC_TIMEOUT`, `CATALINA_ASYNC_ERROR`: see Servlet containers.
- Probe `JETTY_HTTP` (Module `servers/jetty`): hooks `org.eclipse.jetty.servlet.ServletHandler#doHandle`; begins the request of Jetty 9 to 11. Probe `JETTY12_HTTP`: hooks `ServletChannel#handle` of `org.eclipse.jetty.ee10.servlet` and `org.eclipse.jetty.ee11.servlet`; begins the request of Jetty 12. Probes `JETTY_ASYNC_*`, `JETTY12_ASYNC_*`: see Servlet containers.
- Probe `UNDERTOW_HTTP_2` (Module `servers/undertow`): hooks `io.undertow.server.Connectors#executeRootHandler`; begins the request of Undertow from its exchange. Probes `UNDERTOW_ASYNC_START`, `UNDERTOW_ASYNC_END`, `UNDERTOW_ASYNC_TIMEOUT`, `UNDERTOW_ASYNC_ERROR`, `UNDERTOW_ASYNC_ABORT`: see Servlet containers.
- Probe `SPRING_MVC_HANDLER` (Module `http/spring-mvc`): hooks `org.springframework.web.servlet.DispatcherServlet#getHandler`; records the route (`http.route`) and, for an annotated controller method, `code.function.name` (`<controller class>.<method>`). Not a begin point: it runs inside the request's server Span. It records no arguments and no result.
- Probe `SPRING_MVC_EXCEPTION` (Module `http/spring-mvc`): hooks `DispatcherServlet#processHandlerException`; marks the request as failed (`error.type` is the exception class) when the exception is resolved into a status of 500 or more, or when no resolver resolves it and `DispatcherServlet` rethrows it. An exception resolved into a status below 500 (a `409` answered by an `@ExceptionHandler`) records no `error.type`.
- Probe `SPRING_MVC_RENDER` (Module `http/spring-mvc`): hooks `DispatcherServlet#render`; records `spring.mvc.view.name` and `spring.mvc.view.render_duration`. It reads no model value and no rendered output.
- Probe `WEBFLUX_BEGIN` (Module `libs/webflux`): hooks the exit of the constructors of `reactor.netty.http.server.HttpServerOperations` whose first argument is the `Connection` (not the copy constructor of a WebSocket upgrade); begins the request of Reactor Netty as an `http` Async Span keyed by that operations object, continuing the incoming trace context. Skipped inside a servlet request (servlet-hosted WebFlux) and for paths excluded by `http.trace.exclude`.
- Probe `WEBFLUX_EXCHANGE` (Module `libs/webflux`): hooks `org.springframework.web.server.adapter.HttpWebHandlerAdapter#createExchange`; the exchange becomes a second key of the request.
- Probe `WEBFLUX_HANDLER` (Module `libs/webflux`): hooks every `org.springframework.web.reactive.HandlerAdapter#handle`; records `http.route` from the best matching pattern (annotated and functional endpoints) and `code.function.name` for an annotated controller method.
- Probes `WEBFLUX_EXCEPTION`, `WEBFLUX_UNRESOLVED`, `WEBFLUX_UNRESOLVED_OBS` (Module `libs/webflux`): hook every `org.springframework.web.server.WebExceptionHandler#handle` (Spring Boot's error handler included) and `HttpWebHandlerAdapter#handleUnresolvedError` (the Framework 6.0 form and the 6.1+ form); keep the exception for the request, and record it as `error.type` only when the response status is 500 or more, or the request ends without a status (an exception the handlers answer with a 4xx records none, whatever its own status).
- Probes `WEBFLUX_END`, `WEBFLUX_ERROR`, `WEBFLUX_ABORT`, `WEBFLUX_ABORT_INTERNAL` (Module `libs/webflux`): hook the terminal callbacks of the operations object: `onOutboundComplete` (the response is written), `ChannelOperations#onError` and `onOutboundError` (a handler or write error), `onInboundClose`, `ChannelOperations#dispose`, `ChannelOperations#terminate` and `terminateInternal` (Reactor Netty 1.1.24 and later; a cancel or a client abort). The first one ends the request; the later ones change nothing.
- Probes `WEBFLUX_RESUME`, `REACTOR_HANDOFF`, `REACTOR_RESUME`, `REACTOR_HANDOFF_VT`, `REACTOR_RESUME_VT` (Module `libs/webflux`): hand the request's context over to the event loop and to Reactor scheduler threads (see Spring WebFlux).
- Probes `NETTY_LOOPS`, `NETTY_ACCEPT`, `NETTY_INACTIVE` (Module `libs/webflux`): hook `reactor.netty.resources.LoopResources#onServer`, `onClient` and `onServerSelect`, `reactor.netty.transport.ServerTransport$Acceptor#channelRead` and `reactor.netty.channel.ChannelOperationsHandler#channelInactive`; feed the Reactor Netty gauges.
- Probes `SPRING_MVC_STREAM_INIT`, `SPRING_MVC_STREAM_SEND`, `SPRING_MVC_STREAM_SEND_OBJECT`, `SPRING_MVC_STREAM_JSON`, `SPRING_MVC_STREAM_SSE` (Module `http/spring-mvc`): hook `org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter#initialize`, `#sendInternal(Set)` and `#send(Object, MediaType)` (that class only: `SseEmitter` sends through `sendInternal(Set)`), `ReactiveTypeHandler$JsonEmitterSubscriber#send(Object)`, which makes an element of a JSON-lines value and the newline sent after it one event, and `SseEmitter#send(SseEventBuilder)`, which makes the parts of one event one event on Spring 6.0.0 to 6.0.8 (no `sendInternal(Set)` there: `SseEmitter` sends each part through `send(Object, MediaType)`); mark and count streaming responses (see Streaming responses).
- Probes `WEBFLUX_STREAM_SSE`, `WEBFLUX_STREAM_WRITE`, `WEBFLUX_STREAM_EVENT`, `WEBFLUX_STREAM_JACKSON2`, `WEBFLUX_STREAM_JACKSON3`, `WEBFLUX_STREAM_ENCODE`, `WEBFLUX_STREAM_HINTS` (Module `libs/webflux`): hook the generic `write` of `org.springframework.http.codec.ServerSentEventHttpMessageWriter` and `EncoderHttpMessageWriter`, `ServerSentEventHttpMessageWriter#encodeEvent`, `encodeStreamingValue` of `org.springframework.http.codec.json.AbstractJackson2Encoder` and of `org.springframework.http.codec.AbstractJacksonEncoder` (Jackson 3, Framework 7), every `org.springframework.core.codec.Encoder#encodeValue`, and the static `org.springframework.core.codec.Hints#merge(Map, String, Object)` (the Jackson encoders pass a merged copy of the hints on when the Reactor context is not empty); mark and count streaming responses (see Streaming responses).
- Probe `WLS_HTTP` (Module `servers/wls`) and Probe `GRIZZLY_HTTP` (Module `servers/grizzly`): count the requests of WebLogic and Grizzly in the metrics of the group, with route `(unmatched)`.

## Servlet containers

The embedded container of every Boot line begins the request's one server Span: Tomcat 10.1 (Boot 3.0 to 3.5) and 11
(4.x), Jetty 11 (3.0, 3.1), Jetty 12.0 ee10 (3.2 to 3.5) and 12.1 ee11 (4.x), Undertow 2.3 (3.0 to 3.5); Tomcat 9,
Jetty 9 and 10 and the `javax` Undertow of Boot 2.7 match the same names.

- Tomcat: begin point `StandardEngineValve#invoke`, request key the connector `Request`, terminal event `AsyncContextImpl#fireOnComplete`, markers `AsyncContextImpl#timeout` and `#setErrorState` (which also runs the error page, bound to the open request).
- Jetty 9 to 11: begin point `ServletHandler#doHandle`, request key the base `Request`, terminal event `HttpChannelState#completed`, markers `HttpChannelState#onTimeout`, `#onError` and `#asyncError`, abort marker `HttpChannel#abort`; a dispatch that throws or calls `sendError` (`HttpChannelState#isSendError` still set at its return) stays open for Jetty's ERROR dispatch (the error page) and ends at `#completed`.
- Jetty 12: begin point `ServletChannel#handle` (the async child Span begins at `#dispatchAsync`), request key the servlet API request, registered under it at `ServletChannelState#startAsync`, terminal event `ServletChannelState#completed`, markers `ServletChannelState#onTimeout`, `#onError` and `#asyncError`, abort marker an `HttpOutput#write` or `#flush` that throws.
- Undertow: begin point `Connectors#executeRootHandler` (not on the I/O thread), request key the `HttpServerExchange`, registered under it at `io.undertow.servlet.spec.HttpServletRequestImpl#startAsync`, terminal event `HttpServerExchange#invokeExchangeCompleteListeners`, markers `io.undertow.servlet.spec.AsyncContextImpl#onAsyncTimeout` and `#handleError`, abort marker a `ServletOutputStreamImpl#write` or `#flush` that throws, or a closed connection at the terminal event.

- A sync request ends with the dispatch that began it.
- A servlet async request (`startAsync` without a completion inside the first dispatch; on Undertow: an exchange
  that is not complete when the dispatch returns) stays open after its first dispatch. Its server Span keeps that
  dispatch's Call Tree and ends at the container's terminal event, from whichever thread reports it, with the
  duration counted from the first dispatch; the request is counted once in `http.server.request.duration` and stays
  in `http.server.active_requests` until then.
- A later dispatch of the open request (`AsyncContext.dispatch`, `DeferredResult`) begins no second server Span: it
  makes a child Span of Trace Type `async` with that dispatch's Call Tree. The container's own error page for the
  open request (Tomcat `setErrorState`, a Jetty 9 to 11 ERROR dispatch) begins no Span at all.
  A Jetty 12 `handle()` call that only completes the request makes no Span.
- `zorka.http.async.outcome` on the server Span of an async request: `timeout` when the container's timeout fired,
  `abort` when an I/O error (a client that went away) ended it, `error` for any other error, else `complete`. A
  timeout without another error has `error.type` `timeout`, an abort seen only as a closed connection `_OTHER`.
- Tomcat and Jetty 9 to 11 reuse their request objects: a new request on a key whose async request never saw its
  terminal event ends that stale request first (outcome `error`, `error.type` `_OTHER`).
- Undertow runs a servlet request first on its XNIO I/O thread, which hands it to a worker thread: only the worker
  pass begins the request.
- No `AsyncListener` is registered and no request, response or `AsyncContext` is wrapped. An async request whose
  terminal event never comes leaves the active requests after `tracer.async.timeout` (a stream: `http.stream.timeout`;
  no metric call).

## Trace Types and attributes

- Trace Type `http`; technology attribute `span.kind` (`SERVER`); attributes `http.request.method`, `url.path` (the path, never the query), `url.scheme`, `server.address`, `server.port`, `client.address`, `network.protocol.version`, `user_agent.original`, `http.request.body.size` (when the request declares a length), `http.response.status_code`, `http.route` (when a framework Module sets the route template, for example Spring MVC), `enduser.id` (the authenticated user), `error.type` and `exception.message` (a failed request), `servlet.info` (a servlet that no container Probe begun), `zorka.http.async.outcome` (an async request, see Servlet containers and Spring WebFlux); Trace Type `async` for a redispatch of a servlet async request. With capture switched on: `http.request.header.<key>`, `http.response.header.<key>`, `http.request.param.<key>`, `http.request.cookie.<key>`, `http.response.cookie.<key>`. Names are described in `install/common/names.md`.
- Other Modules add to the server Span through Module `http`: an attribute, the route and a handled error, from the request thread or, after the request was registered under a key, from any thread. The request ends once, at its terminal event, whichever thread reports it.

## Spring MVC

Module `http/spring-mvc` (Module Trigger `org.springframework.web.servlet`) adds the Spring MVC data to the server Span of the request. It has no Span, metric or Zabbix family of its own: the route is the label of `http.server.request.duration`, which replaces the former `spring.handler.duration`, and the Spring `spring` Span of the handler is gone. One registration serves Spring Framework 5.3 (`javax.servlet`) and 6.0 to 7.1 (`jakarta.servlet`).

- `http.route`: the pattern Spring matched, without the context path (`/mvc/items/{id}`); the static-resource catch-all `/**` counts as a match. Only the first (`REQUEST`) dispatch of a request sets it: a forward, an include, an `/error` dispatch or an asynchronous dispatch never replaces the route or the handler. A request that no mapping matched (including requests that never reach `DispatcherServlet`) has no `http.route` and is counted with the route `(unmatched)`, so URLs with ids never become series.
- `code.function.name`: `<controller class>.<method>` of the handler method, set with the route. Functional endpoints (`RouterFunction`) and `HttpRequestHandler`s have a route but no `code.function.name`.
- `error.type`: follows the OpenTelemetry HTTP rules. An exception resolved into a 4xx response records none; a resolved 5xx and an unresolved exception record the exception class. The request still ends in exactly one terminal event, with the status the application sent.
- `spring.mvc.view.name`: the view of the response: its name (`mvc/greeting`), `redirect` or `forward` for a name that starts with `redirect:` or `forward:` (the rest can carry URLs, ids and query strings), or the simple class name of a `View` object that has no name. `spring.mvc.view.render_duration`: seconds spent in `DispatcherServlet.render`, view resolution included. The view is recorded in every dispatch type; a later render (an error view) overwrites the earlier one.

## Spring WebFlux

Module `libs/webflux` (Module Triggers `org.springframework.web.server`, `org.springframework.web.reactive`,
`reactor.netty.http.server`, `reactor.core.scheduler`) traces Spring WebFlux served by Reactor Netty. One registration
serves Spring Framework 6.0 to 7.1 and Reactor Netty 1.1 to 1.4.

- Each request is one `http` server Span, an Async Span begun when Reactor Netty creates the request's operations object and ended by its terminal event, on whichever thread it happens. Its attributes are those of the server requests above, plus `zorka.http.async.outcome`: `complete` (the response was written, a 500 written by an error handler included), `error` (a handler or write error) or `abort` (a cancel or a client abort before the response completed). A handler error before the status line was sent has `http.response.status_code` 500 while the connection is open (Reactor Netty answers 500); on a closed connection, and for an abort before the status line was sent, there is none.
- Keys: the request is registered under the Reactor Netty operations object (what Spring's `getNativeRequest()` and `getNativeResponse()` return) and under the `ServerWebExchange` Spring makes for it. Other Modules reach it through `HttpModule.webExchange(exchange)`, which unwraps exchange decorators (`exchange.mutate()`).
- Hand-off: each inbound message of the request (its head, body chunks) runs its synchronous part of the pipeline (mapping, argument resolution, controller) in a child Span of Trace Type `async` with a Call Tree, below the server Span. Each task that a Reactor scheduler makes while the thread is in such a Span (`publishOn`, `subscribeOn`, `delay`, timeouts, `Schedulers.fromExecutor`, Spring's blocking execution) is resumed on the scheduler thread in a child Span of its own, so WebClient calls made there belong to the request's trace. Tasks are never wrapped; one table operation per scheduled task. Resumed Spans of one request join its trace; at most 256 Spans wait for their trace to end (the Async Span limit), so a very long upload or stream drops the later ones.
- `http.route` and `code.function.name` as for Spring MVC; a request that no handler mapping matched has no `http.route` and is counted with route `(unmatched)`.
- Servlet-hosted WebFlux (on Tomcat, Jetty or Undertow through the servlet adapter) has no Reactor Netty request: the servlet's server Span is the request's Span, and the route and handler land on it.
- Nothing is added to the application: no Reactor operator, subscriber or `WebFilter`, no listener on channels, nothing read from or registered into the `ObservationRegistry`.

## Streaming responses

- A streaming response is an SSE response or a Spring MVC `ResponseBodyEmitter`/`SseEmitter` (also a reactive value that Spring MVC streams through an emitter), or a WebFlux body written as `text/event-stream`, `application/x-ndjson` or `application/stream+json`. Its server Span gets `http.response.streaming` (`true`) when the stream starts, and at the request's terminal event `http.response.stream.events`, `http.response.stream.size` and `http.response.stream.close`.
- Start: Spring MVC at `ResponseBodyEmitter#initialize` on the request thread; WebFlux at the return of the writer's `write`, for the server request that the response's `getNativeResponse()` (through response decorators) belongs to. Client requests written by the same writers are not streams.
- Events: Spring MVC counts each emitter send (one `SseEmitter` event, one `ResponseBodyEmitter#send`), sends made before `initialize` included, once each; an element of a JSON-lines value (`application/x-ndjson`, `application/stream+json`) and the `"\n"` Spring sends after it are one event, any other `"\n"` sent is an event of its own; WebFlux SSE counts each event (`encodeEvent`), other WebFlux streams each encoded element (`encodeStreamingValue` of the Jackson encoders, `Encoder#encodeValue` of the others).
- `http.response.stream.size` counts what is known without serializing: Spring MVC: the `CharSequence` parts (UTF-8) and `byte[]` parts of each send, SSE field text (`data:`, `id:`) included, objects converted by a message converter not counted; WebFlux: the buffers the encoders return for the elements and `CharSequence` SSE data (UTF-8), SSE framing not counted. It is not the exact number of bytes on the wire.
- `http.response.stream.close`: servlet streams take it from the request's outcome: `complete` (`disconnect` when a send failed with an `IOException`), `timeout` (the container's async timeout), `disconnect` (client abort), `error`. The first `IOException` of a Spring MVC emitter send ends an async request at once, with outcome `abort`, close `disconnect` and `error.type` the exception's class; the container's own end of it later is ignored (one terminal event), so a client that went away is not reported as a timeout; WebFlux streams: `complete` (the response was written), `disconnect` (a cancel or a closed connection), `error`. A stream that ends with its first dispatch (no async) has `error` when the request failed, else `complete` or `disconnect` as above.
- The stream ends at the request's terminal event, exactly once: it is counted in `http.server.stream.duration` (from the start of the stream) and not in `http.server.request.duration`; `http.server.active_requests` counts it until then.
- An open stream is not expired by `tracer.async.timeout` (default 300000 ms), however long it stays open: once it streams, the request and its server Span are kept for up to `http.stream.timeout`, counted from when the request went async (async registration or detach; for WebFlux on Reactor Netty from the begin of the request), and end as above. Other async requests, and a request that has not started to stream yet (a WebFlux handler that waits longer than `tracer.async.timeout` for its first element to write), expire as before.
- `StreamingResponseBody`, `Resource` and `InputStreamResource` downloads and other long responses without events are ordinary requests. Emitters, publishers, output streams and buffers are never wrapped or replaced: the Probes only read the arguments and results of the hooked methods. Stream states are kept under weak keys (the emitter, the WebFlux hints map), at most `tracer.async.max` of them; a stream that does not fit is not counted (agent statistic `AsyncOverflow`). What was sent to an emitter that is not initialized within `tracer.async.timeout` is forgotten.

## Metrics

- Metric `http.server.request.duration` (seconds, per request): Prometheus `http_server_request_duration_seconds` with labels `http_request_method`, `http_route` and `http_response_status_code` (and `error_type` for failed requests); a request without a route has route `(unmatched)`. Zabbix keys `http.server.calls[{#METHOD},{#ROUTE},{#STATUS_CODE}]`, `http.server.errors`, `http.server.time`, `http.server.max`, `http.server.avg1`, `http.server.avg5`, `http.server.avg15`, `http.server.threads` and `http.server.discovery`, LLD macros `{#METHOD}`, `{#ROUTE}`, `{#STATUS_CODE}`; missing arguments sum all series. `http.server.threads` is not measured for this group and reads 0: the requests in progress are `http.server.active_requests`.
- Metric `http.server.stream.duration` (seconds, per streaming response, from the start of the stream to its end): Prometheus `http_server_stream_duration_seconds` with labels `http_request_method`, `http_route` and `http_response_stream_close` (and `error_type` for failed streams); Zabbix family `http.server.stream`: keys `http.server.stream.calls[{#METHOD},{#ROUTE},{#CLOSE}]`, `http.server.stream.errors`, `http.server.stream.time`, `http.server.stream.max`, `http.server.stream.avg1`, `http.server.stream.avg5`, `http.server.stream.avg15`, `http.server.stream.threads` (reads 0) and `http.server.stream.discovery`.
- Metric `http.server.active_requests` (requests in progress): Prometheus `http_server_active_requests`; Zabbix key `http.server.active_requests.value[]`.
- Metric `netty.eventloop.pending_tasks` (tasks, Module `libs/webflux`): the tasks waiting in the loops of a Reactor Netty event-loop group, summed per group and read at each collection; server and client share the loops. Prometheus `netty_eventloop_pending_tasks` with label `netty_eventloop_group` (the loops' thread-name prefix: `reactor-http-nio`, or `reactor-http-epoll` where Reactor Netty uses the native transport, as on Linux); Zabbix keys `netty.eventloops.value[{#GROUP}]` and `netty.eventloops.discovery`.
- Metric `netty.server.connection.count` (connections, Module `libs/webflux`): the open connections of a Reactor Netty server, per local port, counted at accept and at close. Prometheus `netty_server_connection_count` with label `server_port`; Zabbix keys `netty.server.connections.value[{#PORT}]` and `netty.server.connections.discovery`. Connections accepted before the agent started are not counted.
- Metric `zorka.tag.duration` (seconds, only with `http.tags`): Prometheus `zorka_tag_duration_seconds` with labels `zorka_tag_group` (`http`) and `zorka_tag`; Zabbix keys `zorka.tag.calls[{#GROUP},{#TAG}]` and the other `zorka.tag` keys.

## Template

- File `templates/zabbix7/zorka_http_server.yaml`; templates `Zorka http.server` and `Zorka http.server active`; items of the calls, errors and times of all requests, peak threads (reads 0, see Metrics), the requests in progress, and discovery of the series by method, route and status code; the same for streaming responses (family `http.server.stream`, discovery by method, route and close reason); the Reactor Netty pending tasks per loop group and open connections per port, with their discovery.

## Limits

- Undertow: a request handled entirely on the XNIO I/O thread (a plain `HttpHandler` that answers without
  dispatching to a worker, no servlet) is not traced and not counted.
- Jetty 12: a redispatch requested while the first dispatch is still handling (a `DeferredResult` set or a
  `CompletableFuture` completed while the handler runs, a `dispatch()` called while the handler runs) runs inside
  the first dispatch, on the same thread. It makes no `async` child Span: its calls are part of the first
  dispatch's server Span.
- Undertow, and rarely Jetty 12: a redispatch that runs on another thread before the first dispatch has returned
  begins no second server Span, but it also makes no `async` child Span: its Call Tree is not recorded. On Jetty 12
  this happens only in the short window after the first dispatch has stopped handling and before it has returned.
- Spring MVC: the render Probe does not depend on the template engine, but only Thymeleaf is tested; handler arguments, results and a per-handler metric are not recorded.
- Spring WebFlux: only on Reactor Netty and servlet containers; WebFlux on Undertow or Jetty 12 core handlers has no Async Span. A request that never reaches a terminal callback (a WebSocket upgrade) ends at `tracer.async.timeout` without a metric call. WebClient, codec timing and WebSockets are not covered by these Probes. Each request sends at least two trace records (its server Span and the Span of the event loop), so bursts fill the trace output queue (`tracer.net.http.qlen`, 1024 records) twice as fast as servlet requests; records that find it full are dropped.
- Streaming responses: a stream whose end is never seen (or one open longer than `http.stream.timeout`) is forgotten when that time passes: no server Span, no `http.server.stream.duration` call, and it leaves `http.server.active_requests` then. Until it ends, an async stream holds one of the `tracer.async.max` entries, with the Call Tree of its first dispatch.
- Not covered: request and response bodies; the query string (never recorded). Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
