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
with no trace per record; the lag and the rebalances of each consumer group are read from the clients' own metrics.
Module `messaging/kafka` registers it; its Module Triggers are `org.apache.kafka`,
`org.springframework.kafka` and `reactor.kafka`, so it is created when the application loads the Kafka client (or list
it in `modules`). Sends through Spring Kafka's `KafkaTemplate` and through Reactor Kafka are traced by the same Probes,
since they go through `KafkaProducer.send`.

## Key and default

- Key `kafka.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `kafka.instrument = no` no Kafka Probe is registered.
- The producer Probes need the tracer: with `tracer = no` only the consumer Probes `KAFKA_POLL`, `KAFKA_COMMIT` and `KAFKA_CONSUMER_INIT` are registered (metrics only, no `receive` Span), and no `send` metric is taken, because it is counted at the end of the publish Span. The trace context is written into the record headers only with `tracer.distributed = yes`, in the format of `tracer.propagation`. No data options and no obsolete keys.

## Libraries and Boot lines

- Library kafka-clients (`org.apache.kafka:kafka-clients`) 3.3.2 to 4.4.0; the hooked classes and members have the same names on all of them, except `KafkaConsumer#poll(long)`, which 4.x no longer has. There is no `javax` or `jakarta` package in Kafka, so one Probe serves every Boot line.
- Boot lines 3.0 to 4.2: managed (Spring Boot manages kafka-clients and Spring Kafka on every line).

## Probes

- Probe `KAFKA_SEND_BEGIN`: hooks the constructor of `org.apache.kafka.clients.producer.KafkaProducer$AppendCallbacks` with exactly the arguments `KafkaProducer`, `Callback`, `ProducerInterceptors`, `ProducerRecord` (not the synthetic bridge constructor of 3.x), which the producer runs once per record with the record actually sent, after the interceptors; begins the publish Span of the record, keyed by that `AppendCallbacks`, as a child of the current Span (a root Span outside a trace), and writes its trace context into the record headers.
- Probe `KAFKA_SEND`: hooks `org.apache.kafka.clients.producer.KafkaProducer#send(ProducerRecord)` and `#send(ProducerRecord, Callback)`, only the outermost call of a thread (re-entry guard `kafka.send`); ends the publish Span with the error when the send fails before the record is appended: a returned failed future (for example the metadata `TimeoutException` after `max.block.ms`) or an exception thrown from `send`.
- Probe `KAFKA_SEND_ACK`: hooks `org.apache.kafka.clients.producer.KafkaProducer$AppendCallbacks#onCompletion(RecordMetadata, Exception)`, which the client runs once per record on the broker ack, a failure, a batch expiry or an abort; sets the partition and offset of the ack and ends the publish Span, with the error passed. A second end of the same Span does nothing.
- Probe `KAFKA_POLL`: hooks `org.apache.kafka.clients.consumer.KafkaConsumer#poll(java.time.Duration)` and `#poll(long)` (3.x), only the outermost call of a thread (re-entry guard `kafka.poll`); counts the poll's duration and the records it returned per topic. Inside a trace (a Span open on the polling thread) the poll is also a `receive` Span with links to the trace contexts of the returned records; outside a trace it adds no Span.
- Probe `KAFKA_COMMIT`: hooks `org.apache.kafka.clients.consumer.KafkaConsumer#commitSync` (all four overloads), only the outermost call of a thread (re-entry guard `kafka.commit`); counts its duration, with `error.type` when it throws.
- Probe `KAFKA_CONSUMER_INIT`: hooks the package-private constructor `org.apache.kafka.clients.consumer.KafkaConsumer(ConsumerConfig, Deserializer, Deserializer)`, in which every public constructor ends; on return it only queues the consumer and its configuration for the collector thread (the queue holds at most `metrics.series.max` consumers between two collections; more are dropped and counted in `StateDropped`). Each collection (every `metrics.interval`) then reads, for each live consumer, the client's own metric registry (`metrics` of the 3.3 to 3.6 consumer, `delegate.metrics` of the classic and the `group.protocol=consumer` consumers of 3.7 and later) and the group from the configuration (`group.id`). The consumer is held weakly, at most `metrics.series.max` of them (more are dropped and counted in `StateDropped`, with one warning), and dropped when it is closed or collected. No consumer method is called: only the registry's sensors and metrics are read, as the client's own JMX reporter does, so the consumer's single-thread guard is never taken.

## Trace Types and attributes

- Trace Type `messaging`; technology attribute `messaging.system` (always `kafka`).
- Publish Span: `messaging.operation.type` and `messaging.operation.name` (`send`); `messaging.destination.name` (the topic); `messaging.destination.partition.id` (the partition the record names, else the partition of the ack); `messaging.kafka.offset` (the offset of the ack); `messaging.client.id` (the producer's `client.id`); `span.kind` (`PRODUCER`); `error.type` (the class name of the exception) when the send fails; `zorka.links` when the record already had a trace context (set by the application, or by an earlier send of the same record), which is left as it is; the agent attributes (`agent.attrs.*`, e.g. `local.service`, `host.name`, `process.pid`).
- Receive Span (inside a trace only): `messaging.operation.type` (`receive`), `messaging.operation.name` (`poll`), `messaging.batch.message_count` (the records returned), `messaging.consumer.group.name` (when the consumer has a group), and `zorka.links` (the trace contexts of the returned records, at most 16; the rest are counted in `zorka.links.dropped`).
- Never recorded: record keys and values, header values other than the trace context, `server.address` and `server.port` (a producer talks to many brokers). Names are described in `install/common/names.md`.

## Metrics

- The first three metrics of the group are shared messaging metrics (the same series as the other messaging Modules, told apart by `messaging.system`), with the labels `messaging.system` (`kafka`), `messaging.operation.name`, `messaging.destination.name` and `messaging.consumer.group.name`, each set only where it applies.
- For the shared messaging metrics, the consumer group is read from the consumer (the 3.3 to 3.6 consumer, and the classic and the new `group.protocol=consumer` consumers of 3.7 and later); the label is absent when the consumer has no group, and for the new consumer before it first joined its group. The lag and rebalance metrics below take it from the consumer's configuration (`group.id`), so it is present from the start.
- Metric `messaging.client.operation.duration` (seconds): one per publish Span, from the send to the ack (operation `send`, the topic); one per `poll` and one per `commitSync` (operation `poll` or `commit`, the consumer group); Prometheus `messaging_client_operation_duration_seconds` with labels `messaging_system`, `messaging_operation_name`, `messaging_destination_name`, `messaging_consumer_group_name` (and `error_type` for errors); Zabbix keys `messaging.client.calls[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]`, `messaging.client.errors`, `messaging.client.time`, `messaging.client.max`, `messaging.client.avg1`, `messaging.client.avg5`, `messaging.client.avg15`, `messaging.client.threads` and `messaging.client.discovery`, LLD macros `{#MESSAGING_SYSTEM}`, `{#MESSAGING_OPERATION_NAME}`, `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`.
- Metric `messaging.client.sent.messages` (messages): one per publish Span at its end (operation `send`, the topic, and `error.type` for a failed send); Prometheus `messaging_client_sent_messages_total` with the same labels and `error_type`; Zabbix keys `messaging.sent.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` (summed over `error.type`) and `messaging.sent.discovery`, the same LLD macros.
- Metric `messaging.client.consumed.messages` (messages): the records each `poll` returned, per topic (operation `poll`, the topic, the consumer group); Prometheus `messaging_client_consumed_messages_total` with the same labels; Zabbix keys `messaging.consumed.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` and `messaging.consumed.discovery`, the same LLD macros.
- Metric `messaging.kafka.consumer.lag` (messages, a gauge; zorka-specific): per consumer group and topic, the sum of the client's own `records-lag` of every partition assigned to the consumers of that group in this JVM (the sensors `<topic>-<partition>.records-lag`; the deprecated `….records-lag.deprecated` sensors of 4.x and the topic tags, which read `_` for `.` up to 3.9, are not used). Labels `messaging.consumer.group.name` (absent when the consumer has no group) and `messaging.destination.name` (the topic); Prometheus `messaging_kafka_consumer_lag` with labels `messaging_consumer_group_name`, `messaging_destination_name`; Zabbix keys `messaging.kafka.consumer.lag.value[{#MESSAGING_CONSUMER_GROUP_NAME},{#MESSAGING_DESTINATION_NAME}]` and `messaging.kafka.consumer.lag.discovery`, LLD macros `{#MESSAGING_CONSUMER_GROUP_NAME}`, `{#MESSAGING_DESTINATION_NAME}`.
  - The value is the client's lag as of the consumer's last drained fetch: the client records it only when it hands out fetched records of the partition. A paused or stalled consumer shows its last lag: it does not grow with the records produced meanwhile, and changes only after the consumer fetches again.
  - A partition leaves the sum when it is revoked (the client removes its sensor); a closed or collected consumer leaves it at the next collection, and series no consumer reports any more are removed. A non-finite value, or a sensor whose read fails, is skipped for that collection.
- Metric `messaging.kafka.consumer.rebalances` (rebalances, a counter; zorka-specific): the rebalances of the consumers per consumer group, fed by the growth of each consumer's `rebalance-total` and, with `error.type` = `_OTHER`, `failed-rebalance-total`; a consumer that closes never lowers it. Labels `messaging.consumer.group.name`, `error.type`; Prometheus `messaging_kafka_consumer_rebalances_total`; Zabbix keys `messaging.kafka.consumer.rebalances.count[{#NAME}]` (summed over `error.type`) and `messaging.kafka.consumer.rebalances.discovery`, LLD macro `{#NAME}`.

## Template

- The shared messaging metrics are in `templates/zabbix7/zorka_messaging.yaml` (templates `Zorka messaging` and `Zorka messaging active`), with the totals and discovery rules of `messaging.client`, `messaging.sent` and `messaging.consumed` for every messaging Module.
- File `templates/zabbix7/zorka_kafka.yaml`; templates `Zorka kafka` and `Zorka kafka active`; items with the totals `messaging.kafka.consumer.lag.value[]` and `messaging.kafka.consumer.rebalances.count[]`, and the discovery rules `messaging.kafka.consumer.lag.discovery[]` (lag per group and topic) and `messaging.kafka.consumer.rebalances.discovery[]` (rebalances per group).

## Limits

- Not covered: Spring Kafka listener traces, retries and dead-letter topics, Reactor Kafka receivers; transactions (`beginTransaction`, `commitTransaction`, `abortTransaction`); the outcome of `commitAsync`; poll-gap statistics; per-record traces of plain `poll` loops; `MockProducer`, `MockConsumer` and other `Producer` and `Consumer` implementations; Kafka Streams, Connect and the AdminClient.
- Consumer lag is the client's own view, per topic over the partitions assigned in this JVM only: no broker-side lag (log-end and committed offsets, which would need consumer or admin calls with network I/O), no lag of consumers in other JVMs or of groups with no live consumer here, no per-partition series and no `records-lag-max` or `-avg`.
- The trace context is written before the record is serialised. A record that is sent again keeps the context of its first send, which becomes a link of the new publish Span; the headers of a sent record are read-only, and the agent never writes to them.
- A `send` made from inside a producer interceptor's `onSend` (before the outer `send` creates its record callbacks) is not told apart from the outer one: the nested `send`'s publish Span can take the place of the outer one, and a failure of the outer `send` then ends the wrong Span. A `send` made from a callback or from `onSendError` after a synchronous failure is handled correctly.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
