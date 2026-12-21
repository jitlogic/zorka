---
layout: docs
title: "Probe Group kafka"
short: "kafka"
comment: "Kafka producers and consumers of kafka-clients"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 55
---

The Probe Group `kafka` traces and counts the messages of the Kafka Java client (kafka-clients): every record a
`KafkaProducer` sends is a publish Span that ends when the broker acknowledges it (or the send fails), and its trace
context goes out in the record headers; `KafkaConsumer` polls and commits are counted in the shared messaging metrics,
with no trace per record. Module `messaging/kafka` registers it; its Module Triggers are `org.apache.kafka`,
`org.springframework.kafka` and `reactor.kafka`, so it is created when the application loads the Kafka client (or list
it in `modules`). Sends through Spring Kafka's `KafkaTemplate` and through Reactor Kafka are traced by the same Probes,
since they go through `KafkaProducer.send`.

## Key and default

- Key `kafka.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `kafka.instrument = no` no Kafka Probe is registered.
- The producer Probes need the tracer: with `tracer = no` only the consumer Probes `KAFKA_POLL` and `KAFKA_COMMIT` are registered (metrics only, no `receive` Span), and no `send` metric is taken, because it is counted at the end of the publish Span. The trace context is written into the record headers only with `tracer.distributed = yes`, in the format of `tracer.propagation`. No data options and no obsolete keys.

## Libraries and Boot lines

- Library kafka-clients (`org.apache.kafka:kafka-clients`) 3.3.2 to 4.4.0; the hooked classes and members have the same names on all of them, except `KafkaConsumer#poll(long)`, which 4.x no longer has. There is no `javax` or `jakarta` package in Kafka, so one Probe serves every Boot line.
- Boot lines 3.0 to 4.2: managed (Spring Boot manages kafka-clients and Spring Kafka on every line).

## Probes

- Probe `KAFKA_SEND_BEGIN`: hooks the constructor of `org.apache.kafka.clients.producer.KafkaProducer$AppendCallbacks` with exactly the arguments `KafkaProducer`, `Callback`, `ProducerInterceptors`, `ProducerRecord` (not the synthetic bridge constructor of 3.x), which the producer runs once per record with the record actually sent, after the interceptors; begins the publish Span of the record, keyed by that `AppendCallbacks`, as a child of the current Span (a root Span outside a trace), and writes its trace context into the record headers.
- Probe `KAFKA_SEND`: hooks `org.apache.kafka.clients.producer.KafkaProducer#send(ProducerRecord)` and `#send(ProducerRecord, Callback)`, only the outermost call of a thread (re-entry guard `kafka.send`); ends the publish Span with the error when the send fails before the record is appended: a returned failed future (for example the metadata `TimeoutException` after `max.block.ms`) or an exception thrown from `send`.
- Probe `KAFKA_SEND_ACK`: hooks `org.apache.kafka.clients.producer.KafkaProducer$AppendCallbacks#onCompletion(RecordMetadata, Exception)`, which the client runs once per record on the broker ack, a failure, a batch expiry or an abort; sets the partition and offset of the ack and ends the publish Span, with the error passed. A second end of the same Span does nothing.
- Probe `KAFKA_POLL`: hooks `org.apache.kafka.clients.consumer.KafkaConsumer#poll(java.time.Duration)` and `#poll(long)` (3.x), only the outermost call of a thread (re-entry guard `kafka.poll`); counts the poll's duration and the records it returned per topic. Inside a trace (a Span open on the polling thread) the poll is also a `receive` Span with links to the trace contexts of the returned records; outside a trace it adds no Span.
- Probe `KAFKA_COMMIT`: hooks `org.apache.kafka.clients.consumer.KafkaConsumer#commitSync` (all four overloads), only the outermost call of a thread (re-entry guard `kafka.commit`); counts its duration, with `error.type` when it throws.

## Trace Types and attributes

- Trace Type `messaging`; technology attribute `messaging.system` (always `kafka`).
- Publish Span: `messaging.operation.type` and `messaging.operation.name` (`send`); `messaging.destination.name` (the topic); `messaging.destination.partition.id` (the partition the record names, else the partition of the ack); `messaging.kafka.offset` (the offset of the ack); `messaging.client.id` (the producer's `client.id`); `span.kind` (`PRODUCER`); `error.type` (the class name of the exception) when the send fails; `zorka.links` when the record already had a trace context (set by the application, or by an earlier send of the same record), which is left as it is; the agent attributes (`agent.attrs.*`, e.g. `local.service`, `host.name`, `process.pid`).
- Receive Span (inside a trace only): `messaging.operation.type` (`receive`), `messaging.operation.name` (`poll`), `messaging.batch.message_count` (the records returned), `messaging.consumer.group.name` (when the consumer has a group), and `zorka.links` (the trace contexts of the returned records, at most 16; the rest are counted in `zorka.links.dropped`).
- Never recorded: record keys and values, header values other than the trace context, `server.address` and `server.port` (a producer talks to many brokers). Names are described in `install/common/names.md`.

## Metrics

- Every metric of the group is a shared messaging metric (the same series as the other messaging Modules, told apart by `messaging.system`), with the labels `messaging.system` (`kafka`), `messaging.operation.name`, `messaging.destination.name` and `messaging.consumer.group.name`, each set only where it applies.
- Metric `messaging.client.operation.duration` (seconds): one per publish Span, from the send to the ack (operation `send`, the topic); one per `poll` and one per `commitSync` (operation `poll` or `commit`, the consumer group); Prometheus `messaging_client_operation_duration_seconds` with labels `messaging_system`, `messaging_operation_name`, `messaging_destination_name`, `messaging_consumer_group_name` (and `error_type` for errors); Zabbix keys `messaging.client.calls[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]`, `messaging.client.errors`, `messaging.client.time`, `messaging.client.max`, `messaging.client.avg1`, `messaging.client.avg5`, `messaging.client.avg15`, `messaging.client.threads` and `messaging.client.discovery`, LLD macros `{#MESSAGING_SYSTEM}`, `{#MESSAGING_OPERATION_NAME}`, `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`.
- Metric `messaging.client.sent.messages` (messages): one per publish Span at its end (operation `send`, the topic, and `error.type` for a failed send); Prometheus `messaging_client_sent_messages_total` with the same labels and `error_type`; Zabbix keys `messaging.sent.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` (summed over `error.type`) and `messaging.sent.discovery`, the same LLD macros.
- Metric `messaging.client.consumed.messages` (messages): the records each `poll` returned, per topic (operation `poll`, the topic, the consumer group); Prometheus `messaging_client_consumed_messages_total` with the same labels; Zabbix keys `messaging.consumed.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` and `messaging.consumed.discovery`, the same LLD macros.
- The consumer group is read from the consumer (the 3.3 to 3.6 consumer, and the classic and the new `group.protocol=consumer` consumers of 3.7 and later); the label is absent when the consumer has no group, and for the new consumer before it first joined its group.

## Template

- The group has no template file of its own: its metrics are in `templates/zabbix7/zorka_messaging.yaml` (templates `Zorka messaging` and `Zorka messaging active`), with the totals and discovery rules of `messaging.client`, `messaging.sent` and `messaging.consumed` for every messaging Module.

## Limits

- Not covered: consumer lag and rebalance counts (KAFKA-LAG), Spring Kafka listener traces, retries and dead-letter topics, Reactor Kafka receivers; transactions (`beginTransaction`, `commitTransaction`, `abortTransaction`); the outcome of `commitAsync`; poll-gap statistics; per-record traces of plain `poll` loops; `MockProducer`, `MockConsumer` and other `Producer` and `Consumer` implementations; Kafka Streams, Connect and the AdminClient.
- The trace context is written before the record is serialised. A record that is sent again keeps the context of its first send, which becomes a link of the new publish Span; the headers of a sent record are read-only, and the agent never writes to them.
- A `send` made from inside a producer interceptor's `onSend` (before the outer `send` creates its record callbacks) is not told apart from the outer one: the nested `send`'s publish Span can take the place of the outer one, and a failure of the outer `send` then ends the wrong Span. A `send` made from a callback or from `onSendError` after a synchronous failure is handled correctly.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
