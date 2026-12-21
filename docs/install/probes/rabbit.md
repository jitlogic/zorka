---
layout: docs
title: "Probe Group rabbit"
short: "rabbit"
comment: "RabbitMQ over AMQP 0-9-1 (spring-rabbit, amqp-client)"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 60
---

The Probe Group `rabbit` traces and counts RabbitMQ messaging over AMQP 0-9-1 of spring-rabbit and of the RabbitMQ
Java client (amqp-client): every message a `RabbitTemplate` or a `Channel.basicPublish` sends is one `send` Span (the
outermost layer makes it, so a template send through the client's channel is still one Span), and the template writes
its trace context into the message headers; every delivery a Spring listener container hands to its listener, and
every delivery of an application's own `Consumer`, is a `process` root Span that continues the sender's trace. Module
`messaging/rabbit` registers it; its Module Triggers are `com.rabbitmq` and `org.springframework.amqp.rabbit`, so it
is created when the application loads either (or list it in `modules`).

## Key and default

- Key `rabbit.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `rabbit.instrument = no` no RabbitMQ Probe is registered and no series of system `rabbitmq` is exported. No data options.
- Replaces the obsolete key `spring.amqp.rabbit`, which is ignored with one warning; `spring.trace` and `spring.stats` of Module `libs/spring5`, which only the former Spring AMQP Probes read, are obsolete and ignored with one warning each too.
- Spans follow the tracer (`tracer = yes`); the trace context is written into and read from the message only with `tracer.distributed = yes`, in the headers of `tracer.propagation`. The metrics are recorded with the tracer off too.

## Libraries and Boot lines

- Library spring-rabbit (`org.springframework.amqp:spring-rabbit`) 3.0.10 to 4.2.1 and amqp-client (`com.rabbitmq:amqp-client`) 5.16.1 to 5.37.1; the hooked classes and members have the same names on all of them, and amqp-client 5.37 (Boot lines 4.1 and 4.2) adds the `ByteBuffer` form of `basicPublish`, which has a matcher of its own. There is no `javax` or `jakarta` package in either, so one Probe serves every Boot line.
- Boot lines 3.0 to 4.2: managed (Spring Boot manages spring-rabbit and amqp-client on every line; on 4.2 through `spring-boot-starter-rabbitmq`).

## Probes

- Probe `SPRING_RABBIT_SEND`: hooks `org.springframework.amqp.rabbit.core.RabbitTemplate#send(String, String, Message, CorrelationData)`, where every `send` and `convertAndSend` funnels, only the outermost publish of a thread (re-entry guard `rabbit.publish`); records the `send` Span. A broker that is down fails here, before the message is published, so the failure is an error of this Span. Null exchange and routing key arguments are the template's defaults.
- Probe `SPRING_RABBIT_DO_SEND`: hooks `RabbitTemplate#doSend(Channel, String, String, Message, boolean, CorrelationData)` (guard `rabbit.publish`), reached by the request/reply paths (`sendAndReceive`, `convertSendAndReceive`) without `send`; records their `send` Span.
- Probe `SPRING_RABBIT_TO_RABBIT`: hooks `RabbitTemplate#sendToRabbit(Channel, String, String, boolean, Message)`, the last Spring frame before the client publishes, after the template's post-processors and the application's own Micrometer observation wrote their headers; records no Span of its own: it adds the message attributes and `server.*` to the current `send` Span and writes that Span's trace context into the message headers (a trace context already there is kept and becomes a link).
- Probe `SPRING_RABBIT_LISTENER`: hooks `org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer#executeListener(Channel, Object)` (re-entry guard `rabbit.listener`), which every listener container (`SimpleMessageListenerContainer`, `DirectMessageListenerContainer`, `DirectReplyToMessageListenerContainer`) calls with a `Message` or a `List` of them; records the `process` root Span: a single message continues the trace context in its headers; a batch has no parent and links the context of every message.
- Probe `RABBIT_CLIENT_PUBLISH`: hooks `com.rabbitmq.client.impl.ChannelN#basicPublish(String, String, boolean, boolean, AMQP.BasicProperties, byte[])` and, as a second matcher, the 7-argument `ByteBuffer`/`WriteListener` form of amqp-client 5.37; every `basicPublish` overload, the auto-recovering channel and Spring's channel proxies end up here (guard `rabbit.publish`: inside a template publish it adds nothing). Records the `send` Span of an application's own publish; it writes no trace context (see Limits).
- Probe `RABBIT_CLIENT_CONSUMER`: hooks `handleDelivery(String, Envelope, AMQP.BasicProperties, byte[])` of every class implementing `com.rabbitmq.client.Consumer` (re-entry guard `rabbit.consumer`); records the `process` root Span of the delivery, continuing the trace context in its headers. Deliveries to consumers whose class name starts with `org.springframework.amqp.rabbit.` (Spring's own consumers: their messages are traced by `SPRING_RABBIT_LISTENER`), `com.rabbitmq.client.RpcClient`, `com.rabbitmq.client.RpcServer` or `com.rabbitmq.client.observation.` are skipped. Lambda callbacks of `basicConsume(…, DeliverCallback, …)` are traced through the client's adapter class.

## Trace Types and attributes

- Trace Type `messaging`; technology attribute `messaging.system` (always `rabbitmq`), with `network.protocol.name` (`amqp`) and `network.protocol.version` (`0.9.1`).
- `send` Span: `messaging.operation.type` and `messaging.operation.name` (`send`); `messaging.destination.name` (`{exchange}:{routing key}`, only the one that is not empty, `amq.default` for the default exchange without routing key); `messaging.rabbitmq.destination.routing_key` (when not empty); `messaging.destination.temporary` (a direct reply-to routing key `amq.rabbitmq.reply-to…`) and `messaging.destination.anonymous` (a server- or Spring-named queue, `amq.gen-…`, `spring.gen-…`); `messaging.message.id`, `messaging.message.conversation_id` (the correlation id), `messaging.message.body.size`; `server.address` (the broker's IP address, no lookup) and `server.port`; `span.kind` (`PRODUCER`); `error.type` (the class name of the exception) when the send fails; `zorka.links` when the message already had a trace context. Template sends also have `messaging.client.id` (the connection id), `messaging.rabbitmq.message.delivery_mode`, `messaging.rabbitmq.message.content_type`, `messaging.rabbitmq.message.priority` and `messaging.rabbitmq.message.header.<key>` (one per header of the message as published, the written trace context included), set when the `send` Span ends.
- `process` root Span: `messaging.operation.type` and `messaging.operation.name` (`process`); `messaging.destination.name` (`{exchange}:{routing key}:{queue}` without empty parts; the client's consumers know no queue: `{exchange}:{routing key}`); `messaging.rabbitmq.destination.routing_key`, `messaging.destination.temporary`, `messaging.destination.anonymous` as above; `messaging.rabbitmq.message.delivery_tag`, `messaging.message.id`, `messaging.message.conversation_id`, `messaging.message.body.size`; `server.address` and `server.port` (of the listener's channel, or of a `DefaultConsumer`'s channel); Spring listeners also `messaging.client.id` (the connection id) and, for a single message, `messaging.rabbitmq.message.content_type`, `messaging.rabbitmq.message.priority` and `messaging.rabbitmq.message.header.<key>` (one per header); `error.type` when the listener throws. A batch (a `List` of messages) has `messaging.batch.message_count` and `zorka.links` (at most 16; the rest are counted in `zorka.links.dropped`), and the destination of its first message.
- Names are described in `install/common/names.md`.

## Metrics

- Every metric of the group is a shared messaging metric (the same series as the other messaging Modules, told apart by `messaging.system`), with the labels `messaging.system` (`rabbitmq`), `messaging.operation.name` and `messaging.destination.name`; `messaging.consumer.group.name` is never set. The destination label is bounded: the exchange, or the routing key for the default exchange (which is the queue); on a Spring listener the queue it consumes; never a routing key of a named exchange (topic routing keys may carry ids). Temporary and anonymous destinations are labelled `(temporary)`.
- Metric `messaging.client.operation.duration` (seconds): one per `send` Span (operation `send`); Prometheus `messaging_client_operation_duration_seconds` with labels `messaging_system`, `messaging_operation_name`, `messaging_destination_name` (and `error_type` for errors); Zabbix keys `messaging.client.calls[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]`, `messaging.client.errors`, `messaging.client.time`, `messaging.client.max`, `messaging.client.avg1`, `messaging.client.avg5`, `messaging.client.avg15`, `messaging.client.threads` and `messaging.client.discovery`, LLD macros `{#MESSAGING_SYSTEM}`, `{#MESSAGING_OPERATION_NAME}`, `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`.
- Metric `messaging.client.sent.messages` (messages): one per `send` Span (operation `send`, and `error.type` for a failed send); Prometheus `messaging_client_sent_messages_total` with the same labels and `error_type`; Zabbix keys `messaging.sent.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` (summed over `error.type`) and `messaging.sent.discovery`, the same LLD macros.
- Metric `messaging.process.duration` (seconds): one per `process` root Span (operation `process`); Prometheus `messaging_process_duration_seconds` with the same labels; Zabbix keys `messaging.process.calls[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]`, `messaging.process.errors`, `messaging.process.time`, `messaging.process.max`, `messaging.process.avg1`, `messaging.process.avg5`, `messaging.process.avg15`, `messaging.process.threads` and `messaging.process.discovery`, the same LLD macros.
- Metric `messaging.client.consumed.messages` (messages): one per `process` root Span, the batch size for a batch; Prometheus `messaging_client_consumed_messages_total` with the same labels; Zabbix keys `messaging.consumed.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` and `messaging.consumed.discovery`, the same LLD macros.

## Template

- The group has no template file of its own: its metrics are in `templates/zabbix7/zorka_messaging.yaml` (templates `Zorka messaging` and `Zorka messaging active`), with the totals and discovery rules of `messaging.client`, `messaging.process`, `messaging.sent` and `messaging.consumed` for every messaging Module.

## Limits

- An application's own `basicPublish` gets no trace context: the `BasicProperties` are immutable and their headers map may be shared by the application between messages or threads, so the agent never writes it (a context the application put there becomes a link). Its consumers start new traces unless the producer wrote a context (a `RabbitTemplate`, another agent).
- The trace context written into a Spring `Message` stays in its headers after the send. An application that sends the same `Message` object again publishes the first send's context: the later `send` Span only links to it, and the consumers of the later send are parented to the first `send` Span.
- Not covered: publisher confirms and returns, RabbitMQ Streams and the AMQP 1.0 clients (Probe Group `amqp`); pull receives (`basicGet`, `RabbitTemplate.receive*`); `RpcClient` and `RpcServer` traces; the client's `MetricsCollector`, channel and connection gauges and recovery events; redelivery and requeue counts; the replies `RabbitTemplate`'s own reply consumers take; `BatchingRabbitTemplate` sends are one Span per flushed batch, not per message. Spring Integration AMQP adapters and the Cloud Stream Rabbit binder run inside these Spans. The libraries' own Micrometer observations and meters are left alone.
- Direct reply-to replies a `DirectReplyToMessageListenerContainer` receives are `process` roots labelled `(temporary)`.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
