---
layout: docs
title: "Probe Group amqp"
short: "amqp"
comment: "AMQP 1.0 clients (Qpid ProtonJ2, Spring AMQP client)"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 10
---

The Probe Group `amqp` traces and counts AMQP 1.0 messaging of the Qpid ProtonJ2 client and of the Spring AMQP client
built on it: every send is a `send` Span that writes its trace context into the message, with a `settle` Async Span
that ends when the broker settles the delivery; every delivery a Spring AMQP client listener container hands to its
listener is a `process` root Span that continues the sender's trace; pull receives inside a trace are `receive` Spans.
Module `messaging/amqp` registers it; its Module Triggers are `org.apache.qpid.protonj2` and
`org.springframework.amqp.client`, so it is created when the application loads either (or list it in `modules`). The
e2e scenarios run against RabbitMQ 4 (native AMQP 1.0).

## Key and default

- Key `amqp.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `amqp.instrument = no` no AMQP Probe is registered and no series of system `amqp` is exported. No data options and no obsolete keys.
- The group needs the tracer: with `tracer = no` no AMQP Probe is registered either, because the settle Span, the sent count and the consumer's parent rest on Spans the tracer follows. The trace context is written into and read from the message only with `tracer.distributed = yes`, in the headers of `tracer.propagation`.

## Libraries and Boot lines

- Library Qpid ProtonJ2 client (`org.apache.qpid:protonj2-client`) 1.1.0 to 1.4.0, and the Spring AMQP client (`org.springframework.amqp:spring-amqp-client`) 4.1.4 to 4.2.1; the hooked classes and members have the same names on all of them. There is no `javax` or `jakarta` package in either, so one Probe serves every Boot line.
- Boot line 4.1: managed (protonj2-client 1.1.0, the application configures the Spring AMQP client itself). Boot line 4.2: managed (protonj2-client 1.4.0, `spring-boot-starter-amqp`). Earlier lines: no AMQP 1.0 client, no e2e stack.

## Probes

- Probe `PROTONJ2_SEND`: hooks `send` and `trySend` (one and two arguments) of the classes implementing `org.apache.qpid.protonj2.client.Sender`; records the `send` Span and writes its context into the message's application properties before the client encodes it (a trace context the application put there is kept and becomes a link). On return with a tracker the broker has not settled yet, begins the `settle` Async Span, keyed by the tracker and a child of the `send` Span; when the outcome arrived before `send` returned, the `settle` Span ends at once with it. A tracker that is settled here and not by the broker (a sender with `DeliveryMode.AT_MOST_ONCE`) gets `messaging.amqp.disposition=presettled` on the `send` Span and is counted as sent at once; a `trySend` that returns no tracker gets no `settle` Span.
- Probe `PROTONJ2_SETTLED`: hooks `org.apache.qpid.protonj2.client.impl.ClientTrackable#processDeliveryUpdated`, the client's own path for the broker's disposition; when the delivery is remotely settled, ends the `settle` Span with the broker's outcome: `accepted` without error; `rejected`, `released` and `modified` as errors of that type; `transactional` (a send inside a transaction, whose own outcome the agent does not read) and `settled` (no outcome) without error. An update that does not settle ends nothing.
- Probe `PROTONJ2_LOCAL_SETTLE`: hooks `org.apache.qpid.protonj2.client.impl.ClientTrackable#settle()` and `#disposition(DeliveryState, boolean)`; when the application settles the tracker first (a `disposition` with `settle` true), ends the `settle` Span without error as `settled`, since no outcome of the broker will follow (the local state reaches the delivery only later, on the connection's event loop, so it is not recorded); when the broker's outcome had already arrived, ends it with that outcome as `PROTONJ2_SETTLED` does. The first end of a `settle` Span wins.
- Probe `SPRING_AMQP_CLIENT_LISTENER`: hooks `org.springframework.amqp.client.listener.AmqpMessageListenerContainer#doInvokeListener(Delivery, Runnable)`; records the `process` root Span of a listener delivery (the container receives outside any trace). Its parent is the trace context in the message when the delivery is decoded on this path anyway: for a `MessageListener` and for the `AmqpMessagingListenerAdapter` of `@AmqpListener` methods; the agent reads the message Spring decodes.
- Probe `PROTONJ2_RECEIVE`: hooks `receive()`, `receive(long, TimeUnit)` and `tryReceive()` of the classes implementing `org.apache.qpid.protonj2.client.Receiver`, only inside a trace; records a `receive` Span and counts a returned delivery as consumed. Returned deliveries are not decoded.
- Probe `PROTONJ2_DISPOSITION`: hooks `org.apache.qpid.protonj2.client.impl.ClientReceiverLinkType.disposition`, through which a delivery's `accept`, `release`, `reject`, `modified`, `disposition` and `settle` pass, only inside a trace; sets `messaging.amqp.disposition` of the current Span (the listener's `process` Span) to the state the application chose (the delivery's own state changes later, on the connection's event loop).

## Trace Types and attributes

- Trace Type `messaging`; technology attribute `messaging.system` (always `amqp`, zorka's value: OpenTelemetry has none for AMQP 1.0); attributes `messaging.operation.type` and `messaging.operation.name` (`send`, `settle`, `process`, `receive`), `messaging.destination.name` (the queue or exchange of a RabbitMQ address `/queues/{queue}` or `/exchanges/{exchange}[/{key}]`, percent-decoded; another broker's address as given; for a send the message's `to` address, else the sender's), `messaging.destination.temporary` (a dynamic node, or RabbitMQ's direct reply-to `amq.rabbitmq.reply-to.*`), `messaging.destination.anonymous` (an anonymous sender, or a server-named `amq.gen-*` queue), `messaging.message.id` (send), `messaging.amqp.disposition` (see the Probes), `network.protocol.name` (`amqp`), `network.protocol.version` (`1.0`), `server.address` and `server.port` (send, from the connection), `span.kind` (`PRODUCER` on `send`, `CONSUMER` on `process`, `CLIENT` on `receive` with `tracer.distributed = yes`), `error.type` (the exception class, or the broker's outcome on a `settle` Span), `zorka.links` when the application put a trace context of its own into the message, and the agent attributes (`agent.attrs.*`). Names are described in `install/common/names.md`.

## Metrics

- The group has no metric family of its own: it records the shared messaging metrics, labelled `messaging.system` (`amqp`), `messaging.operation.name`, `messaging.destination.name` (`(temporary)` for a temporary node or a server-named `amq.gen-*` queue; an anonymous sender writing to a named queue keeps the queue name) and, for the call metrics' errors, `error.type`.
- Metric `messaging.client.operation.duration` (seconds): `send` from the `send` Spans, `settle` from the `settle` Spans (from the send to the broker's outcome), `receive` from in-trace receives; Prometheus `messaging_client_operation_duration_seconds` with labels `messaging_system`, `messaging_operation_name`, `messaging_destination_name`, `error_type`; Zabbix keys `messaging.client.calls[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` and the other `messaging.client` keys. `messaging.client.threads` is not measured for this group and reads 0.
- Metric `messaging.client.sent.messages` (one per broker outcome or pre-settled send, operation `send`): Prometheus `messaging_client_sent_messages_total`; Zabbix key `messaging.sent.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]`.
- Metric `messaging.process.duration` (seconds, one per listener delivery, operation `process`): Prometheus `messaging_process_duration_seconds`; Zabbix keys `messaging.process.calls[…]` and the other `messaging.process` keys. `messaging.process.threads` is not measured for this group and reads 0.
- Metric `messaging.client.consumed.messages` (one per listener delivery and per delivery an in-trace receive returns): Prometheus `messaging_client_consumed_messages_total`; Zabbix key `messaging.consumed.count[…]`. LLD macros `{#MESSAGING_SYSTEM}`, `{#MESSAGING_OPERATION_NAME}`, `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`.

## Template

- No template file of its own (there is no `zorka_amqp.yaml`): the shared messaging metrics are in `templates/zabbix7/zorka_messaging.yaml`, templates `Zorka messaging` and `Zorka messaging active`, whose discovery rules find the series of system `amqp` with the other messaging clients'.

## Limits

- Not covered: the streaming API (`StreamSender`, `StreamReceiver`, raw input streams), transactions, session and connection events and reconnects, credit and pending-delivery metrics; RabbitMQ's own AMQP 1.0 client (`com.rabbitmq.client:amqp-client`, group `rabbit`); Spring Integration and Spring Cloud Stream on top of the Spring AMQP client; the Micrometer observation of the Spring AMQP client.
- The streaming API is not traced, but a `StreamReceiver`'s deliveries pass through the same internal method as the others: inside a trace, their `accept`, `release`, `reject`, `modified` and `disposition` set `messaging.amqp.disposition` of the current Span too.
- Pull receives outside a trace (a plain receive loop) give neither Spans nor counts: the container's own receives are traced at the listener instead.
- Other `ProtonDeliveryListener`s than Spring's `AmqpMessagingListenerAdapter` get the raw delivery and may read it as a stream: the agent never decodes such a delivery, so their `process` Span has no parent.
- Listener deliveries that ProtonJ2 accepts on receive (the container's default `autoAccept`) carry no `messaging.amqp.disposition`: the acceptance happens inside the receive, outside the listener's Span. With manual acknowledgement (`@AmqpListener(autoAccept = "false")`) the listener's or container's disposition is recorded.
- `messaging.system=amqp` is zorka's value; addresses of brokers other than RabbitMQ are kept as given (no e2e stack for them).
- No message body or application property other than the trace context is recorded.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group kafka](kafka.md)
- [Probe Group rabbit](rabbit.md)
- [Probe Group jms](jms.md)
- [Probe Group pulsar](pulsar.md)
