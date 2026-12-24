---
layout: docs
title: "Probe Group cloud"
short: "cloud"
comment: "Spring Cloud: OpenFeign clients, Stream binding names"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 17
---

The Probe Group `cloud` covers Spring Cloud libraries. Module `spring/cloud` registers it and creates `http`; its Module
Triggers are `feign`, `org.springframework.cloud.openfeign` and `org.springframework.cloud.stream`, so it is created when
the application loads one of these libraries (or list it in `modules`).

OpenFeign: every call of a Feign client is one `http` client Span that names the Feign interface and method. The HTTP
client beneath sends the trace context and adds its attempts to that Span instead of opening a second one.

Spring Cloud Stream: the name of the binding a message goes through is added to Spans that the messaging and integration
groups begin, on the consumer and on the producer side. There is no Span and no metric of its own.

## Key and default

- Key `cloud.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `cloud.instrument = no` no Probe of the group is registered, and a Feign call is an ordinary client Span of the HTTP client beneath it, see [http.client](http.client.md).
- The client Span and its metric follow the settings `http.trace`, `http.trace.time` and `http.stats` of [http.client](http.client.md). The group has no data options and no obsolete keys.
- Spring Cloud Stream: the same key. Its Probes need the tracer: with `tracer = no` none of them is registered. The producer side also needs the handler Spans of group `integration` (key `integration.instrument`, default yes); with `integration.instrument = no` only the consumer attribute is left, see [integration](integration.md).

## Libraries and Boot lines

- OpenFeign: Spring Cloud OpenFeign 4.0.6 to 5.1.1 with feign-core 12.5 to 13.17, paired with every Boot line by the version table: Boot 3.0 and 3.1 with 4.0.6 (feign-core 12.5), 3.2 and 3.3 with 4.1.5 (13.5), 3.4 with 4.2.3 (13.5), 3.5 with 4.3.3 (13.6.1), 4.0 and 4.1 with 5.0.4 (13.6.1), 4.2 with 5.1.1 (13.17). The hooked method is the same on all of them and has no `javax` or `jakarta` type. Feign without Spring Cloud is traced too.
- The e2e stack `integration` calls Feign's default client (`HttpURLConnection`) and its Apache HttpClient 5 client.
- Spring Cloud Stream: versions 4.0.5 to 5.1.1, paired with every Boot line by the version table: Boot 3.0 and 3.1 with 4.0.5, 3.2 and 3.3 with 4.1.6, 3.4 with 4.2.3, 3.5 with 4.3.3, 4.0 and 4.1 with 5.0.6, 4.2 with 5.1.1. No hooked method has a `javax` or `jakarta` type.
- The e2e stack `integration` sends and consumes with the Kafka binder and with the Rabbit binder.

## Probes

- Probe `FEIGN_CLIENT`: hooks `feign.Client#execute(Request, Request.Options)` in every implementing class: Feign's default client, its Apache HttpClient, OkHttp and JDK clients, Spring Cloud's LoadBalancer clients and the application's own. It records method, URL, status and error of the call and the Feign interface method.
- It is an outer client begin point of [http.client](http.client.md) (re-entry guard `http.client`): a client around another one (LoadBalancer, a decorator) and the HTTP client beneath give one Span and one count. Feign's request holds no headers the agent could write, so the HTTP client beneath writes the trace context, on every attempt, with the Feign Span as parent: the default client into its `HttpURLConnection`, the HttpClient 5 client into the request of each hop. A trace header the application set itself, for example in a `RequestInterceptor`, is kept.
- Probe `STREAM_BIND_CONSUMER`: hooks `AbstractMessageChannelBinder#doBindConsumer` (package `org.springframework.cloud.stream.binder`), the base of the Kafka and Rabbit binders; remembers the binding name of the input channel.
- Probe `STREAM_BIND_PRODUCER`: hooks `AbstractMessageChannelBinder#doBindProducer`; keeps the binding name for the thread while the binding is made, also for one that `StreamBridge` makes on its first send.
- Probe `STREAM_SENDING_HANDLER`: hooks the constructor of the binder's outbound handler, `AbstractMessageChannelBinder$SendingHandler`; remembers the binding name of the new handler.
- Probe `STREAM_CONSUME`: hooks `org.springframework.integration.endpoint.MessageProducerSupport#sendMessage`, where the binder's inbound adapter sends into the bound input channel; in a trace it adds the name to the current Span.
- Probe `STREAM_PRODUCE`: hooks `AbstractMessageChannelBinder$SendingHandler#handleMessageInternal`; adds the name to the current Span, the handler's `integration` Span.
- The names are kept by object, held weakly, for at most 1024 bindings; a further binding is not added and one warning is logged.

## Trace Types and attributes

- OpenFeign: Trace Type `http`, `span.kind` `CLIENT`, with the client attributes of [http.client](http.client.md): `http.request.method`, `url.full` (without user info and query), `server.address`, `server.port`, `http.response.status_code`, `http.request.resend_count` (redirects and retries of the HTTP client beneath), `error.type` (the exception class, or the status from 400 up).
- `code.function.name`: the Feign interface and method, `<interface>.<method>` with the full class name, for example `com.example.UserApi.find`. The interface is the one the client was built for, also when the method is inherited. It is absent for a request the application built by hand and gave to a `feign.Client`.
- `stream.binding.name`: the name of the Spring Cloud Stream binding, for example `kafkaIn-in-0` or the output name given to `StreamBridge`. It is never the name of the destination, which the messaging Spans carry already.
- The attribute is on the consumer Span of a delivered message, begun by group [kafka](kafka.md) (Trace Type `messaging`, the `process` Span of the listener) or [rabbit](rabbit.md) (the consumer Span of the listener); a batch consumer has it on the batch Span.
- On the producer side it is on the Trace Type `integration` Span of the binder's outbound handler, which the publish Span of the Kafka or Rabbit client is beneath. That handler has no component name, so the Span has no `integration.endpoint`: the binding name identifies it.

## Metrics

- The group has no metric of its own. A Feign call counts once in `http.client.request.duration`: Prometheus `http_client_request_duration_seconds` with labels `http_request_method`, `server_address`, `http_response_status_code`; the Zabbix keys (`http.client.calls` and the rest of the family) and their LLD macros are described in [http.client](http.client.md).
- Spring Cloud Stream: no metric. Messages are counted by the messaging and integration groups.

## Template

- The group has no Zabbix template of its own yet; the calls show in `templates/zabbix7/zorka_http_client.yaml`.
- Spring Cloud Stream has no metric, so it needs no template.

## Limits

- OpenFeign: Feign's `Retryer` calls the client again for each retry, so every retry is a client Span and a count of its own. Spring Cloud's default never retries.
- With Spring Cloud LoadBalancer the Span belongs to the client in front of it: `url.full` and `server.address` show the logical service name, not the chosen instance. When no instance is available, the LoadBalancer client answers `503` itself: that is a client Span and a failed call although nothing was sent.
- Asynchronous Feign is not covered: `AsyncFeign` and `feign.AsyncClient`, reactive Feign clients. The HTTP client beneath may trace such a request on its own.
- Over an HTTP client the agent does not see, the Span is complete but no trace context is sent.
- Request and response bodies are never recorded; Feign's own Micrometer support is neither used nor changed.
- Spring Cloud Stream reactive functions: a `Flux` output has no outbound handler, so it gets no producer attribute.
- Polled consumers (`PollableMessageSource`) get no attribute.
- Binders other than Kafka and Rabbit are untested; they work if they are built on `AbstractMessageChannelBinder` with Spring Integration adapters. The Kafka Streams binder is not built that way.
- The producer attribute needs Spring Integration's handler Span (`integration.instrument = yes`).
- With group `kafka` or `rabbit` off there is no listener Span, and the consumer attribute may be missing.
- Stream's own retries, dead letter queues, binding states and binder health are not reported, and the application's Micrometer observation of Stream is neither used nor changed.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
