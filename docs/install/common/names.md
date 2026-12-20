---
layout: docs
title: "Attribute and Metric Names"
short: "Names"
comment: "attributes, attribute values, Trace Types, metrics and Zabbix keys that zorka uses and the names of its own"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 120
---

The names that the agent puts on Spans and metrics follow the OpenTelemetry semantic conventions, release 1.37.0.
Where the conventions have no name for something, zorka uses a name of its own. This page lists those names of our own,
and the Trace Types, so that dashboards and queries can rely on them. A name that is on the OpenTelemetry list
(`url.path`, `db.system.name`, `messaging.system`, `rpc.system`, `code.function.name`, ...) is not repeated here; see the
semantic conventions of that release.

## Attributes

Attributes of a Span that are not OpenTelemetry names.

* `component`: the Trace Type of the Span; zico selects the icon and the description of a Span by it.

* `span.kind`: how the Span takes part in the exchange, the technology attribute of Trace Type `http`.

* `job.system`: the scheduler or batch framework that runs a job, the technology attribute of Trace Type `job`.

* `job.name`: the name of the job, shown by zico for Trace Type `job`.

* `integration.endpoint`: the endpoint of an integration flow, shown by zico for Trace Type `integration`.

* `integration.route`: the route of an integration flow, shown by zico when there is no endpoint.

* `mail.operation`: what a mail Span does (send, receive), shown by zico for Trace Type `mail`.

* `breaker.system`: the library that provides a circuit breaker, retry or limit, the technology attribute of Trace Type `breaker`.

* `breaker.name`: the name of the circuit breaker, shown by zico for Trace Type `breaker`.

* `zorka.links`: links of the Span to other traces, as `<traceId>-<spanId>` pairs separated by spaces, at most 16.

* `zorka.links.dropped`: the number of links that did not fit under the limit of `zorka.links`.

## Attribute values

None yet.

## Metrics

* `jvm.thread.started`: the number of threads the JVM has started since it began, a counter (OpenTelemetry has no metric for it; `jvm.thread.count` is the current number).

## Zabbix key families

None yet.

## Trace Types

A Trace Type is the category of a Span; the technology is an attribute (`db.system.name`, `messaging.system`,
`rpc.system`, `job.system`, `breaker.system`). Modules use the constants of `TraceTypes`.

* `http`: an incoming or outgoing HTTP exchange; shown by `url.path`, else `url.full`.

* `db`: a database call; shown by `db.query.text`, else `db.operation.name`.

* `messaging`: sending or receiving a message; shown by `messaging.destination.name`, else `messaging.operation.name`.

* `rpc`: a remote procedure call; shown by `rpc.method`, else `rpc.service`.

* `graphql`: a GraphQL operation; shown by `graphql.operation.name`, else `graphql.operation.type`.

* `websocket`: a WebSocket exchange; shown by `url.path`.

* `job`: a scheduled or batch job; shown by `job.name`.

* `async`: work that finishes on another thread; shown by `code.function.name`.

* `integration`: an integration endpoint or route; shown by `integration.endpoint`, else `integration.route`.

* `mail`: a mail operation; shown by `mail.operation`.

* `startup`: application startup; shown by `service.name`.

* `spring`: framework-internal work of Spring; shown by `code.function.name`.

* `breaker`: a circuit breaker, retry or concurrency limit; shown by `breaker.name`.
