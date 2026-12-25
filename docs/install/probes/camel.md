---
layout: docs
title: "Probe Group camel"
short: "camel"
comment: "Apache Camel routes and endpoint sends"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 15
---

The Probe Group `camel` traces and counts the exchanges of Apache Camel routes: every exchange that enters a route is one
`integration` Span that stays open until the exchange is completed, also when routing goes on on another thread, and
every endpoint send in it is a sub-Span. Module `apache/camel` registers it; its Module Trigger is `org.apache.camel`,
so it is created when the application loads Camel (or list it in `modules`).

## Key and default

- Key `camel.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `camel.instrument = no` no Camel Probe is registered and `integration.route.duration` is not exported. No data options and no obsolete keys.
- With `tracer = no` only `CAMEL_ROUTE` and `CAMEL_COMPLETE` are registered, for the metric. The trace context of incoming messages is read only with `tracer.distributed = yes`.

## Libraries and Boot lines

- Library Apache Camel 4.0 to 4.24, with any component: the hooks are in Camel's core. The hooked members are the same on all of these versions. Camel has no `javax` or `jakarta` variant of them, so one Probe serves every Boot line.
- Camel Spring Boot is paired with the Boot lines by a version table: 3.1 Camel 4.0.0, 3.2 4.3.0, 3.3 4.8.0, 3.4 4.10.0, 3.5 4.14.0, 4.0 4.19.0, 4.1 4.22.0, 4.2 4.24.0. There is no Camel release for Boot 3.0.
- The endpoint hooks of Camel 2 and 3 are kept: Camel 2 gets endpoint Spans, Camel 3.13 and later 3.x versions have the members of the route hooks too. Neither is tested end to end.

## Probes

- Probe `CAMEL_ROUTE`: hooks `org.apache.camel.processor.Pipeline#process(Exchange, AsyncCallback)`, only when the object is an `org.apache.camel.processor.RoutePipeline` (the pipeline of a route); begins the Span of an exchange that enters its first route. When the method returns before the exchange is completed, the Span is kept open as an Async Span, with its Call Tree.
- Probe `CAMEL_COMPLETE`: hooks `org.apache.camel.spi.UnitOfWork#done(Exchange)` in every implementation (`DefaultUnitOfWork`, `MDCUnitOfWork`), on any thread; reads the redelivery count and the error of the exchange, ends the Span and records the metric.
- Probe `CAMEL_ENDPOINT`: hooks `process(Exchange)` and `process(Exchange, AsyncCallback)` of every `org.apache.camel.Producer`, and by name the producers of Camel 2 and 3 `component.http.HttpProducer`, `component.direct.DirectProducer`, `component.direct.DirectBlockingProducer`, `component.directvm.DirectVmProducer` and `component.directvm.DirectVmBlockingProducer`; one Span per send. A producer that sends the same exchange through another producer, or whose sync method calls its async one, is one Span. When the route went on on another thread, the send is a child of the route Span there.

## Trace Types and attributes

- Trace Type `integration`. Route Span: `integration.route` (the route id), `camel.context.name`, `integration.redelivery.count` (redeliveries of Camel's error handler, when above 0), `span.kind` `CONSUMER` with distributed tracing; when the exchange failed, `error.type` (the class of its exception) and the error mark.
- Endpoint Span: `integration.endpoint` (the scheme of the endpoint's URI such as `http`, `direct` or `seda`; `unknown` without a valid one), `code.function.name` (the producer class and `process`), `span.kind` `CLIENT` with distributed tracing; `error.type` and the error mark when the send threw or left an exception on the exchange. The URI itself, its host, path, query and user info are never recorded as an attribute.
- Both carry the agent attributes (`agent.attrs.*`, e.g. `local.service`, `host.name`, `process.pid`). Names are described in `install/common/names.md`.
- A route Span that starts a trace continues the context in the headers of the exchange's message (`traceparent`, `b3`, `x-b3-*`, `uber-trace-id`, as text or bytes). Inside another Span (a servlet request, a listener) it is a child of that Span and the headers are ignored.

## Metrics

- Metric `integration.route.duration` (seconds, one per route Span, from the entry into the route to the completion of the exchange): Prometheus `integration_route_duration_seconds_count`, `_sum` and the other series of the histogram with labels `integration_route` (the route id) and, for failed exchanges, `error_type`.
- Zabbix keys `integration.route.calls[{#ROUTE}]`, `integration.route.errors`, `integration.route.time`, `integration.route.max`, `integration.route.avg1`, `integration.route.avg5`, `integration.route.avg15`, `integration.route.threads` with the same argument, and `integration.route.discovery`, LLD macro `{#ROUTE}`; without an argument they sum all routes (`integration.route.calls[]`). `integration.route.threads` is not measured for this group and reads 0.
- There are no metrics of endpoint sends.

## Template

- File `templates/zabbix7/zorka_camel.yaml`; templates `Zorka camel` and `Zorka camel active`; items with the totals of `integration.route` and the discovery rule `integration.route.discovery[]` with every statistic per route.

## Limits

- An exchange sent to a `direct:` sub-route stays in the Span of its first route: the sub-route gets no Span and no metric record. The exchanges that split, multicast and wire tap make are exchanges of their own and get route Spans when they enter a route.
- Endpoint sends of a split or multicast exchange in a `direct:` route appear under the Span of the outer route, because Camel runs these steps after the sub-route's method has returned. The same holds for an exchange that is transacted before its route starts: its route Span has no Call Tree.
- The Span of an async producer ends when its call returns; the rest of its work is not in it.
- Endpoint sends outside any trace are not traced (a `ProducerTemplate` call in no Span; the route it sends to is). A send that another thread starts before the route's method has returned gets no Span either.
- `integration.redelivery.count` is absent after a failure that was handled: Camel removes the header it comes from.
- More than 10000 exchanges in flight: the Spans of those above end, and are counted, when the route's method returns, not when the exchange is completed.
- With a pooled exchange factory Camel uses exchange objects again; exchanges are told apart by the object.
- An exchange not completed within `tracer.async.timeout` loses its Span; the metric is still recorded at its completion.
- No trace header is written into exchanges or messages, so a trace does not continue over `seda:` or `vm:`; the Probes of the client library under an endpoint (`http.client`, `kafka`, `jms`, …) write theirs into the outgoing request.
- The tracer records the message of an exception, which can quote an endpoint URI; `tracer.exception.message.exclude` leaves the messages of exception classes out.
- Processors and EIPs (choice, split, aggregate) are no Spans; they show in the Call Tree.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group integration](integration.md)
- [Probe Group mail](mail.md)
- [Probe Group cloud](cloud.md)
