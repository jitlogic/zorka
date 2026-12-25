---
layout: docs
title: "Probe Group pulsar"
short: "pulsar"
comment: "Apache Pulsar client and Spring Pulsar"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 60
---

The Probe Group `pulsar` traces and counts Apache Pulsar messages of pulsar-client and of Spring Pulsar: every sent
message is a `send` Span from the send to the client's completion (the broker's receipt or a failure), whose trace
context goes out in the message properties; every message a listener processes is a `process` trace that continues
the sender's trace; receives inside a trace are `receive` Spans. Module `messaging/pulsar` registers it; its Module
Triggers are `org.apache.pulsar`, `org.springframework.pulsar` and `org.apache.pulsar.spring`, so it is created when
the application loads the Pulsar client or Spring Pulsar (or list it in `modules`). `PulsarTemplate` sends, reactive
template sends and raw client sends are traced alike, through the client's own send path.

## Key and default

- Key `pulsar.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `pulsar.instrument = no` no Pulsar Probe is registered and none of its metrics is exported. No data options and no obsolete keys.
- With `tracer = no` only the listener Probes (metrics, no Span) and `PULSAR_NACK` are registered: the send metrics are taken at the end of a `send` Span, and a `receive` Span needs a trace. The trace context is read from and written to the message properties only with `tracer.distributed = yes`, in the format of `tracer.propagation`.

## Libraries and Boot lines

- Library pulsar-client (`pulsar-client`, `pulsar-client-all`, `pulsar-client-original`) 3.1.3 to 4.2.5, and 5.0.1 under the Apache successor; Spring Pulsar (`org.springframework.pulsar:spring-pulsar`) 1.0.12 to 2.0.8; the Apache successor `org.apache.pulsar:pulsar-spring` 3.0.0-M1 (package `org.apache.pulsar.spring`, a milestone built for pulsar-client 5.0.x). There is no `javax` or `jakarta` package in Pulsar; Spring Pulsar and its successor get Probes side by side.
- Boot lines 3.0 and 3.1: no Pulsar support. Boot line 3.2: managed (spring-pulsar 1.0.12, pulsar-client 3.1.3); 3.3: 1.1.13 and 3.2.4; 3.4: 1.2.13 and 3.3.9; 3.5: 1.2.18 and 4.0.11; 4.0: 2.0.8 and 4.1.3; 4.1 and 4.2: 2.0.8 and 4.2.5.
- Boot 4.2 still manages spring-pulsar 2.0.8 but deprecates its Pulsar support in favour of the Apache successor, which Boot does not manage: it is paired with the `pulsar-spring.version` row of the version table of the e2e line files at 4.2 (Coverage Check and unit tests only, no e2e stack: the milestone needs client 5.0.x where Boot 4.2 manages 4.2.5).

## Probes

- Probe `PULSAR_SEND`: hooks `org.apache.pulsar.client.impl.ProducerImpl#sendAsync(Message, SendCallback)`, which every send reaches once per message (single, batched, partitioned, transactional and dead-letter sends); begins the `send` Async Span, keyed by the client's own `SendCallback`, as a child of the current Span (a Root Span when there is none), and writes its trace context into the message properties before the client serializes them.
- Probe `PULSAR_SEND_COMPLETE`: hooks the public `sendComplete` of every class that implements `org.apache.pulsar.client.impl.SendCallback` (`sendComplete(Exception)` in 3.1, `sendComplete(Throwable, OpSendMsgStats)` in 4.x and 5.0) and the private `sendComplete(Throwable)` of `ProducerImpl$DefaultSendMessageCallback` (which 4.2 calls directly), where every completion path of the client ends (the broker's receipt, send timeout, connection loss, full queue, closed producer, discarded batch); ends the `send` Span of the callback and of every callback chained behind it in a batch, each once, with the error if any.
- Probe `PULSAR_LISTENER`: hooks `received(Consumer, Message)` in every class that implements `org.apache.pulsar.client.api.MessageListener`; a `process` trace per message, continuing the trace context of the message properties.
- Probes `SPRING_PULSAR_LISTENER` and `SPRING_PULSAR_LISTENER_APACHE`: hook `received(Consumer, Message, Acknowledgement)` of `MessageListener` implementations, with `org.springframework.pulsar.listener.Acknowledgement` resp. `org.apache.pulsar.spring.listener.Acknowledgement` (the `@PulsarListener` record adapters); as `PULSAR_LISTENER`.
- Probes `SPRING_PULSAR_BATCH_LISTENER` and `SPRING_PULSAR_BATCH_LISTENER_APACHE`: hook `received(Consumer, List)` and `received(Consumer, List, Acknowledgement)` of `org.springframework.pulsar.listener.PulsarBatchMessageListener` resp. `org.apache.pulsar.spring.listener.PulsarBatchMessageListener` implementations; one `process` trace per batch, without parent, with a link to the trace context of each message (at most 16, the rest counted in `zorka.links.dropped`).
- The listener Probes share the re-entry guard `pulsar.process`: nested `received` calls of one message (a 2-argument call that calls the 3-argument one) are one trace.
- Probe `PULSAR_RECEIVE`: hooks `receive()`, `receive(int, TimeUnit)` and `batchReceive()` of `org.apache.pulsar.client.api.Consumer` implementations (re-entry guard `pulsar.receive`), only on a thread inside a trace; a `receive` Span linked to the trace context of the received messages. Spring's listener container receives outside any trace, so it adds no Span.
- Probe `PULSAR_NACK`: hooks every `negativeAcknowledge` of `org.apache.pulsar.client.api.Consumer` implementations (re-entry guard `pulsar.nack`, so delegating calls count once); counts the negatively acknowledged messages.

## Trace Types and attributes

- Trace Type `messaging`; technology attribute `messaging.system` (always `pulsar`); attributes `messaging.operation.type` and `messaging.operation.name` (`send`, `process` or `receive`); `messaging.destination.name` (the full topic name, e.g. `persistent://public/default/orders` also for a producer of the short name `orders`, without a `-partition-<n>` suffix) and `messaging.destination.partition.id` (`<n>`, for a partition); `span.kind` (`PRODUCER` on `send`, `CONSUMER` on `process`, `CLIENT` on `receive` with `tracer.distributed = yes`); `error.type` (the exception's class name) on Spans that are errors.
- On `process` and `receive` Spans also `messaging.consumer.group.name` (the subscription), and for a single message `messaging.message.id` and `messaging.pulsar.message.redelivery_count` (when the message was delivered before); on a batch `process` Span `messaging.batch.message_count`; `zorka.links` on `send` Spans when the application put a trace context of its own into the properties (it is kept as it is), and on batch and `receive` Spans. The agent attributes (`agent.attrs.*`) are on every Span. Names are described in `install/common/names.md`.

## Metrics

- Metric `messaging.client.operation.duration` (seconds, one per sent message, from the send to its completion, shared with the other messaging groups): Prometheus `messaging_client_operation_duration_seconds` with labels `messaging_system` (`pulsar`), `messaging_operation_name` (`send`), `messaging_destination_name` (and `error_type` for failed sends); Zabbix keys `messaging.client.calls[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]`, `messaging.client.errors`, `messaging.client.time`, `messaging.client.max`, `messaging.client.avg1`, `messaging.client.avg5`, `messaging.client.avg15`, `messaging.client.threads` and `messaging.client.discovery`, LLD macros `{#MESSAGING_SYSTEM}`, `{#MESSAGING_OPERATION_NAME}`, `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`. `messaging.client.threads` is not measured for this group and reads 0.
- Metric `messaging.process.duration` (seconds, one per listener call): Prometheus `messaging_process_duration_seconds` with labels `messaging_system`, `messaging_operation_name` (`process`), `messaging_destination_name`, `messaging_consumer_group_name` (and `error_type` for a listener exception); Zabbix keys `messaging.process.calls[...]` and the other `messaging.process` keys, `messaging.process.discovery`, the same LLD macros. `messaging.process.threads` is not measured for this group and reads 0.
- Metric `messaging.client.sent.messages` (counted at the completion of each send): Prometheus `messaging_client_sent_messages_total` with labels `messaging_system`, `messaging_operation_name`, `messaging_destination_name` (and `error_type` for a failed send); Zabbix keys `messaging.sent.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` (summed over `error_type`) and `messaging.sent.discovery`.
- Metric `messaging.client.consumed.messages` (messages processed by listeners and received inside traces): Prometheus `messaging_client_consumed_messages_total` with labels `messaging_system`, `messaging_operation_name` (`process` or `receive`), `messaging_destination_name`, `messaging_consumer_group_name`; Zabbix keys `messaging.consumed.count[...]` and `messaging.consumed.discovery`.
- Metric `messaging.pulsar.nacked.messages` (negatively acknowledged messages; a batch counts its messages): Prometheus `messaging_pulsar_nacked_messages_total` with labels `messaging_destination_name` (absent for a negative acknowledgement by message id) and `messaging_consumer_group_name`; Zabbix keys `messaging.pulsar.nacked.count[{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` and `messaging.pulsar.nacked.discovery`.
- Metric `messaging.pulsar.redelivered.messages` (messages processed or received with a redelivery count above 0): Prometheus `messaging_pulsar_redelivered_messages_total` with the same labels; Zabbix keys `messaging.pulsar.redelivered.count[{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` and `messaging.pulsar.redelivered.discovery`.

## Template

- File `templates/zabbix7/zorka_pulsar.yaml`; templates `Zorka pulsar` and `Zorka pulsar active`; items with the totals of `messaging.pulsar.nacked` and `messaging.pulsar.redelivered` and their discovery rules (one item per destination and subscription).
- The shared families `messaging.client`, `messaging.process`, `messaging.sent` and `messaging.consumed` are in `zorka_messaging.yaml` (templates `Zorka messaging` and `Zorka messaging active`).

## Limits

- Listeners given as lambdas are hidden classes that the agent cannot transform: give the client a named `MessageListener` class to get `process` traces (Spring's `@PulsarListener` adapters are named classes).
- `@ReactivePulsarListener` and pulsar-client-reactive consumers get no per-message trace (that would need wrapping Reactor publishers); their sends are traced by `PULSAR_SEND`.
- `receiveAsync` and `batchReceiveAsync` give no Span; receives outside a trace give neither Span nor count.
- Acknowledgements (`acknowledge*`), consumer reconnects, pending publishes and subscription backlog are neither traced nor counted; a negative acknowledgement is only counted.
- Not covered: the Pulsar binder of Spring Cloud Stream, `PulsarTemplate` Spans of their own, template or listener ids, Spring Pulsar's observation switches, Pulsar's own OpenTelemetry tracing and client metrics (never read or touched), `server.address`/`server.port` (a producer exposes no broker address), transactions, payloads and message keys.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group kafka](kafka.md)
- [Probe Group rabbit](rabbit.md)
- [Probe Group amqp](amqp.md)
- [Probe Group jms](jms.md)
