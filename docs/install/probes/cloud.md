---
layout: docs
title: "Probe Group cloud"
short: "cloud"
comment: "Spring Cloud: OpenFeign clients, Gateway routes, Stream binding names"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 17
---

The Probe Group `cloud` covers Spring Cloud libraries. Module `spring/cloud` registers it and creates `http`; its Module
Triggers are `feign`, `org.springframework.cloud.openfeign`, `org.springframework.cloud.stream` and
`org.springframework.cloud.gateway`, so it is created when the application loads one of these libraries (or list it in
`modules`).

OpenFeign: every call of a Feign client is one `http` client Span that names the Feign interface and method. The HTTP
client beneath sends the trace context and adds its attempts to that Span instead of opening a second one.

Spring Cloud Gateway (WebFlux and Server MVC): the server Span of a request, begun by group `http.server`, gets the id of
the route that matched, and a metric counts the requests of each route. There is no Span of its own.

Spring Cloud Stream: the name of the binding a message goes through is added to Spans that the messaging and integration
groups begin, on the consumer and on the producer side.

## Key and default

- Key `cloud.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `cloud.instrument = no` no Probe of the group is registered, and a Feign call is an ordinary client Span of the HTTP client beneath it, see [http.client](http.client.md).
- The client Span and its metric follow the settings `http.trace`, `http.trace.time` and `http.stats` of [http.client](http.client.md). The group has no data options and no obsolete keys.
- Spring Cloud Gateway: the same key. The attribute and the metric both need group `http.server` (key `http.server.instrument`, default yes) and a request not excluded by `http.trace.include`/`http.trace.exclude`, see [http.server](http.server.md). The attribute is on the server Span, so it also needs `http.trace`; the metric is recorded whatever `http.trace` and `http.stats` say.
- Spring Cloud Stream: the same key. Its Probes need the tracer: with `tracer = no` none of them is registered. The producer side also needs Spring Integration's Module and group, see Limits.

## Libraries and Boot lines

- OpenFeign: Spring Cloud OpenFeign 4.0.6 to 5.1.1 with feign-core 12.5 to 13.17, paired with every Boot line by the version table: Boot 3.0 and 3.1 with 4.0.6 (feign-core 12.5), 3.2 and 3.3 with 4.1.5 (13.5), 3.4 with 4.2.3 (13.5), 3.5 with 4.3.3 (13.6.1), 4.0 and 4.1 with 5.0.4 (13.6.1), 4.2 with 5.1.1 (13.17). The hooked method is the same on all of them and has no `javax` or `jakarta` type. Feign without Spring Cloud is traced too.
- The e2e stack `integration` calls Feign's default client (`HttpURLConnection`) and its Apache HttpClient 5 client.
- Spring Cloud Gateway WebFlux: versions 4.0.9 to 5.1.1, paired with every Boot line by the version table: Boot 3.0 and 3.1 with 4.0.9, 3.2 and 3.3 with 4.1.9, 3.4 with 4.2.7 (artifact `spring-cloud-gateway-server`), 3.5 with 4.3.5, 4.0 and 4.1 with 5.0.6, 4.2 with 5.1.1 (artifact `spring-cloud-gateway-server-webflux`).
- Spring Cloud Gateway Server MVC: versions 4.1.9 to 5.1.1, on Boot 3.2 and later: 3.2 and 3.3 with 4.1.9, 3.4 with 4.2.7 (artifact `spring-cloud-gateway-server-mvc`), 3.5 with 4.3.5, 4.0 and 4.1 with 5.0.6, 4.2 with 5.1.1 (artifact `spring-cloud-gateway-server-webmvc`). No hooked method of either has a `javax` or `jakarta` type.
- The e2e stack `integration` sends requests through a gateway of each kind, with routes made by the Java DSL.
- Spring Cloud Stream: versions 4.0.5 to 5.1.1, paired with every Boot line by the version table: Boot 3.0 and 3.1 with 4.0.5, 3.2 and 3.3 with 4.1.6, 3.4 with 4.2.3, 3.5 with 4.3.3, 4.0 and 4.1 with 5.0.6, 4.2 with 5.1.1. No hooked method has a `javax` or `jakarta` type.
- The e2e stack `integration` sends and consumes with the Kafka binder and with the Rabbit binder.

## Probes

- Probe `FEIGN_CLIENT`: hooks `feign.Client#execute(Request, Request.Options)` in every implementing class: Feign's default client, its Apache HttpClient, OkHttp and JDK clients, Spring Cloud's LoadBalancer clients and the application's own. It records method, URL, status and error of the call and the Feign interface method.
- It is an outer client begin point of [http.client](http.client.md) (re-entry guard `http.client`): a client around another one (LoadBalancer, a decorator) and the HTTP client beneath give one Span and one count. Feign's request holds no headers the agent could write, so the HTTP client beneath writes the trace context, on every attempt, with the Feign Span as parent: the default client into its `HttpURLConnection`, the HttpClient 5 client into the request of each hop. A trace header the application set itself, for example in a `RequestInterceptor`, is kept.
- Probe `GATEWAY_WEBFLUX_ROUTE`: hooks `org.springframework.cloud.gateway.handler.FilteringWebHandler#handle(ServerWebExchange)`, which every request with a matched route enters; reads the id of the route in the exchange and sets it on the open server request, also of a gateway in a servlet container.
- Probe `GATEWAY_MVC_ROUTE`: hooks `org.springframework.cloud.gateway.server.mvc.handler.GatewayDelegatingRouterFunction#route(ServerRequest)`, the router function of every route with an id, made with the Java DSL or from properties; when it matched, its route id is set on the servlet request of the thread. Spring may ask a route more than once for a request; the request still counts once.
- A gateway passes the headers of the incoming request on. A trace header among them reaches the downstream service as it came, and the client Span of the proxied call (group [http.client](http.client.md)) records a link to its context; without one the client Span writes its own, so the downstream service continues the trace. The gateway's server Span continues an incoming trace context either way.
- Probe `STREAM_BIND_CONSUMER`: hooks `AbstractMessageChannelBinder#doBindConsumer` (package `org.springframework.cloud.stream.binder`), the base of the Kafka and Rabbit binders; remembers the binding name of the input channel.
- Probe `STREAM_BIND_PRODUCER`: hooks `AbstractMessageChannelBinder#doBindProducer`; keeps the binding name for the thread while the binding is made, also for one that `StreamBridge` makes on its first send.
- Probe `STREAM_SENDING_HANDLER`: hooks the constructor of the binder's outbound handler, `AbstractMessageChannelBinder$SendingHandler`; remembers the binding name of the new handler.
- Probe `STREAM_CONSUME`: hooks `org.springframework.integration.endpoint.MessageProducerSupport#sendMessage`, where the binder's inbound adapter sends into the bound input channel; in a trace it adds the name to the current Span.
- Probe `STREAM_PRODUCE`: hooks `AbstractMessageChannelBinder$SendingHandler#handleMessageInternal`; adds the name to the current Span, the handler's `integration` Span.
- The names are kept by object, held weakly, for at most 1024 bindings; a further binding is not added and one warning is logged.

## Trace Types and attributes

- OpenFeign: Trace Type `http`, `span.kind` `CLIENT`, with the client attributes of [http.client](http.client.md): `http.request.method`, `url.full` (without user info and query), `server.address`, `server.port`, `http.response.status_code`, `http.request.resend_count` (redirects and retries of the HTTP client beneath), `error.type` (the exception class, or the status from 400 up).
- `code.function.name`: the Feign interface and method, `<interface>.<method>` with the full class name, for example `com.example.UserApi.find`. The interface is the one the client was built for, also when the method is inherited. It is absent for a request the application built by hand and gave to a `feign.Client`.
- `gateway.route.id`: the id of the Spring Cloud Gateway route that matched, on the `http` server Span of the request. A request that no route matched has none.
- `stream.binding.name`: the name of the Spring Cloud Stream binding, for example `kafkaIn-in-0` or the output name given to `StreamBridge`. This is not the destination, which the messaging Spans carry; the two names are equal when the binding has no `destination` of its own, as for a `StreamBridge` send to a dynamic destination without configuration.
- The attribute is on the consumer Span of a delivered message, begun by group [kafka](kafka.md) (Trace Type `messaging`, the `process` Span of the listener) or [rabbit](rabbit.md) (the consumer Span of the listener); a batch consumer has it on the batch Span.
- On the producer side it is on the Trace Type `integration` Span of the binder's outbound handler, which the publish Span of the Kafka or Rabbit client is beneath. That handler has no component name, so the Span has no `integration.endpoint`: the binding name identifies it.

## Metrics

- Metric `gateway.route.request.duration` (seconds, one per request with a matched Spring Cloud Gateway route, from the begin to the end of the server request, as in `http.server.request.duration`): Prometheus `gateway_route_request_duration_seconds_count`, `_sum` and the other series of the histogram with labels `gateway_route_id` and, for failed requests, `error_type` (the `error.type` of the server Span). A streaming response counts too, with its whole duration.
- Zabbix keys `gateway.route.calls[{#ID}]`, `gateway.route.errors`, `gateway.route.time`, `gateway.route.max`, `gateway.route.avg1`, `gateway.route.avg5`, `gateway.route.avg15`, `gateway.route.threads` with the same argument, and `gateway.route.discovery`, LLD macro `{#ID}` (the route id); without an argument they sum all routes (`gateway.route.calls[]`). `gateway.route.threads` is not measured and reads 0.
- OpenFeign has no metric of its own. A Feign call counts once in `http.client.request.duration`: Prometheus `http_client_request_duration_seconds` with labels `http_request_method`, `server_address`, `http_response_status_code`; the Zabbix keys (`http.client.calls` and the rest of the family) and their LLD macros are described in [http.client](http.client.md).
- Spring Cloud Stream: no metric. Messages are counted by the messaging and integration groups.

## Template

- File `templates/zabbix7/zorka_cloud.yaml`; templates `Zorka cloud` and `Zorka cloud active`; items with the totals of `gateway.route` and the discovery rule `gateway.route.discovery[]` with every statistic per route.
- OpenFeign calls show in `templates/zabbix7/zorka_http_client.yaml`.

## Limits

- OpenFeign: Feign's `Retryer` calls the client again for each retry, so every retry is a client Span and a count of its own. Spring Cloud's default never retries.
- With Spring Cloud LoadBalancer the Span belongs to the client in front of it: `url.full` and `server.address` show the logical service name, not the chosen instance. When no instance is available, the LoadBalancer client answers `503` itself: that is a client Span and a failed call although nothing was sent.
- Asynchronous Feign: `feign.AsyncClient` has no Probe of its own. Feign's default async client (the one of `AsyncFeign`) runs the synchronous client on an executor thread, so such a call is a client Span on that thread, not a child of the caller's Span. An async client with its own transport (the async method of `Http2Client`) is traced only by the HTTP client beneath it. Reactive Feign clients have no Probe of their own either.
- A `feign.Client` implemented as a lambda (a hidden class) is not seen; the client it calls then records instead, if it is a class: an HTTP client beneath gives its own Span, without `code.function.name`.
- Over an HTTP client the agent does not see, the Span is complete but no trace context is sent.
- Request and response bodies are never recorded; Feign's own Micrometer support is neither used nor changed.
- Spring Cloud Gateway: the route id is never `http.route`, because it is no URI template. A request proxied by a WebFlux gateway has no `http.route` on its Span and is counted in `http.server.request.duration` with route `(unmatched)`; a request that a handler of the application answers (a controller, a router function), also through a `forward:` route, keeps that handler's pattern. For Gateway Server MVC `http.route` is the path pattern of the matched route, for example `/downstream/**`; without a path predicate the Span has none and the request is counted as `(unmatched)`.
- Give Spring Cloud Gateway routes an id. A Gateway Server MVC route made with the Java DSL without one is not reported (no attribute, no record in the route metric); a WebFlux route made with the Java DSL without one gets a random id at each start of the application, so its series change with every restart.
- Gateway Server MVC starts with Gateway 4.1 (release train 2023.0, Boot 3.2), so there is none on Boot 3.0 and 3.1.
- A request that matched no gateway route has no attribute and no record in the route metric. Neither has a request whose connection was lost without an end the agent saw (`tracer.async.timeout`).
- Gateway filters, predicates and retries are no Spans and have no metrics; the gateway's own Micrometer metrics and observations are neither used nor changed.
- Spring Cloud Stream reactive functions: a `Flux` output has no outbound handler, so it gets no producer attribute.
- Polled consumers (`PollableMessageSource`) get no attribute.
- Binders other than Kafka and Rabbit are untested; they work if they are built on `AbstractMessageChannelBinder` with Spring Integration adapters. The Kafka Streams binder is not built that way.
- The producer attribute needs Spring Integration's handler Span, so the Module `spring/integration` and its group (`integration.instrument = yes`, the default), see [integration](integration.md). With the group off only the consumer attribute is left. With `modules.auto = no` list `spring/integration` in `modules` next to `spring/cloud`: without that Module the attribute lands on the Span around the send, for example the HTTP server Span.
- With group `kafka` or `rabbit` off there is no listener Span, and the consumer attribute may be missing.
- Stream's own retries, dead letter queues, binding states and binder health are not reported, and the application's Micrometer observation of Stream is neither used nor changed.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group integration](integration.md)
- [Probe Group mail](mail.md)
- [Probe Group camel](camel.md)
