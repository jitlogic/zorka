---
layout: docs
title: "Probe Group jms"
short: "jms"
comment: "JMS producers, consumers and listeners (javax.jms, jakarta.jms, Spring JMS, Artemis, ActiveMQ)"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 45
---

The Probe Group `jms` traces and counts JMS messaging through the `javax.jms` and `jakarta.jms` interfaces, whatever
the client: every message an application sends is a `send` Span, every message a listener gets (Spring's listener
containers included) is the root of a `process` trace that continues the trace of its sender, and a message received
with `MessageConsumer.receive*` inside a trace is a `receive` Span. The trace context travels in message properties.
Module `jms` registers it; its Module Triggers are `javax.jms` and `jakarta.jms`, so it is created when the application
loads the JMS API (or list it in `modules`). The Modules `servers/wls` and `servers/glassfish` create it too.

## Key and default

- Key `jms.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `jms.instrument = no` no JMS Probe is registered and no JMS series of the messaging metrics is exported.
- Data options, which add attributes to all three kinds of Span: `jms.fetch.attrs` (message headers `JMSTimestamp`, `JMSCorrelationID`, `JMSDeliveryMode`, `JMSType`, `JMSPriority`, `JMSExpiration`, and `JMSMessageID` on received messages; default yes), `jms.fetch.text` (the text of a `TextMessage`, default `jms.fetch.all`), `jms.fetch.map` (the entries of a `MapMessage`, default `jms.fetch.all`), `jms.fetch.props` (the message properties, default `jms.fetch.all`; trace context properties are never copied), `jms.fetch.all` (default no), `jms.fetch.map.prefix` (default `messaging.jms.message.map.`) and `jms.fetch.props.prefix` (default `messaging.jms.message.property.`).
- Tracing follows `tracer` and `tracer.min.trace.time`; the trace context is written into and read from messages only with `tracer.distributed = yes`.
- Obsolete keys, each logging one warning and otherwise ignored: `jms`, `jms.generic`, `jms.trace`, `jms.trace.time`, `jms.trace.comms`, `jms.stats` (use `jms.instrument`), and `jms.stats.mbean` (the statistics are the metrics below).

## Libraries and Boot lines

- JMS API `jakarta.jms:jakarta.jms-api` 3.0 and 3.1 (`jakarta`) and `javax.jms` 1.1 and 2.0 (`javax`); every Probe is registered under both namespaces with the same matchers.
- Spring JMS (`org.springframework:spring-jms`) 6.0 to 7.1 with `jakarta`, and 5.x with `javax`: `JmsTemplate` sends and receives and the listener containers (`DefaultMessageListenerContainer`, `SimpleMessageListenerContainer`, `@JmsListener`) are covered by the API Probes and `SPRING_JMS_SESSION_LISTENER`; `JmsTemplate` itself is not hooked.
- Artemis client `org.apache.activemq:artemis-jakarta-client` 2.26 to 2.57 (Boot lines 3.0 to 4.2) and `org.apache.artemis:artemis-jakarta-client` 2.53 and 2.57 (Boot lines 4.1 and 4.2): managed, e2e stack `jms-artemis`.
- ActiveMQ Classic client `org.apache.activemq:activemq-client` 5.18 (`javax`, Boot lines 3.1 and 3.2) and 6.1 to 6.3 (`jakarta`, Boot lines 3.3 to 4.2), and `org.apache.activemq:activemq-client-jakarta` 5.18 (Boot lines 3.1 and 3.2): managed from Boot line 3.1, e2e stack `jms-activemq` on 3.5, 4.0 and 4.2.
- `org.messaginghub:pooled-jms` 3.0 to 3.2: its wrapper producers and consumers are matched like any other; the re-entry guards keep one Span per message.
- Boot 2.7 (`javax.jms`, Spring 5): covered by the `javax` Probes; no new e2e stack.

## Probes

- Probes `JAVAX_JMS_SEND` and `JAKARTA_JMS_SEND`: hook `send(Message, …)` of every class that has `javax.jms.MessageProducer` or `jakarta.jms.MessageProducer` anywhere in its hierarchy, and `publish(Message, …)` of `TopicPublisher`; the destination is the producer's `getDestination()`. Records the `send` Span; re-entry guard `jms.send`.
- Probes `JAVAX_JMS_SEND_TO` and `JAKARTA_JMS_SEND_TO`: hook `MessageProducer#send(Destination, Message, …)`, `QueueSender#send(Queue, Message, …)` and `TopicPublisher#publish(Topic, Message, …)` of both namespaces; records the `send` Span; guard `jms.send`.
- Probes `JAVAX_JMS_PRODUCER_SEND` and `JAKARTA_JMS_PRODUCER_SEND`: hook `JMSProducer#send(Destination, Message)` (JMS 2.0; the overloads taking a body delegate to it in Artemis and ActiveMQ Classic); records the `send` Span; guard `jms.send`. A trace context set as a property of the `JMSProducer` counts as the message's own.
- Probes `JAVAX_JMS_LISTENER` and `JAKARTA_JMS_LISTENER`: hook `MessageListener#onMessage(Message)` of both namespaces; records the `process` trace; guard `jms.process`.
- Probe `SPRING_JMS_SESSION_LISTENER`: hooks `org.springframework.jms.listener.SessionAwareMessageListener#onMessage(Message, Session)` with `javax.jms` (Spring 5) and `jakarta.jms` (Spring 6 and 7) types, which Spring's containers call for `@JmsListener` methods and `MessageListenerAdapter`; records the `process` trace; guard `jms.process`, so an adapter's `onMessage(Message)` calling it gives one trace.
- Probes `JAVAX_JMS_RECEIVE` and `JAKARTA_JMS_RECEIVE`: hook `MessageConsumer#receive()`, `receive(long)` and `receiveNoWait()` of both namespaces (`JMSConsumer#receive*` delegates to them); records the `receive` Span; guard `jms.receive`.
- All matchers take the whole class hierarchy (ActiveMQ Classic producers get `MessageProducer` from a superclass, Artemis consumers through `QueueReceiver`, Spring's adapters `SessionAwareMessageListener` from a superclass). One re-entry guard per kind keeps one Span and one count per message across overloads calling each other, `JMSProducer` calling `MessageProducer`, and Spring's caching or pooled wrapper producers calling the client's.

## Trace Types and attributes

- Trace Type `messaging`; technology attribute `messaging.system` (always `jms`); attributes `messaging.operation.type` and `messaging.operation.name` (`send`, `process` or `receive`), `messaging.destination.name` (the queue or topic name: the destination sent to on `send`, the message's `JMSDestination` on `process` and `receive`, except that `receive` takes the consumer's own temporary queue or topic when the message names a plain one, as Artemis does for a received reply), `messaging.destination.temporary` (`true` for a temporary queue or topic), `span.kind` (`PRODUCER` on `send`, `CONSUMER` on `process`, `CLIENT` on `receive`), `error.type` (the exception class) on Spans that are errors, and the agent attributes (`agent.attrs.*`). Names are described in `install/common/names.md`.
- `send` Span: begun by the outermost send call, as the root of a trace when none is open. With `tracer.distributed = yes` its trace context is written into the message as string properties in the headers of `tracer.propagation`, with `-` in a name written as `__dash__` (as OpenTelemetry's JMS instrumentation does; Artemis accepts no `-` in property names). A message that already has a trace context (`traceparent`, `b3`, `x-b3-traceid` or `uber-trace-id`, under the encoded or the raw name) is left as it is, and that context becomes a link (`zorka.links`). A message that cannot be written (already sent, a rejected name) is sent unchanged. `messaging.message.id` is read when the send returns.
- `process` trace: its parent is the context of the message (encoded names first, then raw ones); always `messaging.jms.message.redelivered` (`JMSRedelivered`) and, when the provider sets it, `messaging.jms.message.delivery_count` (`JMSXDeliveryCount`). A listener that throws makes the trace an error.
- `receive` Span: only inside an open trace, as its child; the context of the received message becomes a link, never the parent. A receive that returns no message (a timeout) leaves no Span; receives outside any trace (a listener container's polling loop) give no Span and no metric. Attributes as on `process`.
- With `jms.fetch.*` on: `messaging.message.id`, `messaging.message.conversation_id`, `messaging.jms.message.timestamp`, `messaging.jms.message.delivery_mode`, `messaging.jms.message.type`, `messaging.jms.message.priority`, `messaging.jms.message.expiration`, `messaging.message.body`, `messaging.jms.message.map.{key}` and `messaging.jms.message.property.{key}`.

## Metrics

- Metric `messaging.client.operation.duration` (seconds, one per `send` and per counted `receive`): Prometheus `messaging_client_operation_duration_seconds` with labels `messaging_system` (`jms`), `messaging_operation_name` (`send` or `receive`), `messaging_destination_name` and, for errors, `error_type`; Zabbix keys `messaging.client.calls[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]` (e.g. `messaging.client.calls[jms,send,orders,]`), `messaging.client.errors`, `messaging.client.time`, `messaging.client.max`, `messaging.client.avg1`, `messaging.client.avg5`, `messaging.client.avg15`, `messaging.client.threads` and `messaging.client.discovery`. `messaging.client.threads` is not measured for this group and reads 0.
- Metric `messaging.process.duration` (seconds, one per `process` trace): Prometheus `messaging_process_duration_seconds` with the same labels (`messaging_operation_name` is `process`); Zabbix keys `messaging.process.calls[…]` and the other `messaging.process` keys, `messaging.process.discovery`. `messaging.process.threads` is not measured for this group and reads 0.
- Metric `messaging.client.sent.messages` (one per send, failed ones included): Prometheus `messaging_client_sent_messages_total` with the same labels and, for a failed send, `error_type`; Zabbix key `messaging.sent.count[{#MESSAGING_SYSTEM},{#MESSAGING_OPERATION_NAME},{#MESSAGING_DESTINATION_NAME},{#MESSAGING_CONSUMER_GROUP_NAME}]`.
- Metric `messaging.client.consumed.messages` (one per `process` trace, failed ones included, and per `receive` that returned a message): Prometheus `messaging_client_consumed_messages_total` with the same labels; Zabbix key `messaging.consumed.count[…]`.
- LLD macros `{#MESSAGING_SYSTEM}`, `{#MESSAGING_OPERATION_NAME}`, `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}` (always empty for JMS). Temporary queues and topics are labelled `(temporary)`, their Spans keep the real name.

## Template

- No template of its own: the messaging metrics are shared by all messaging clients and are in `templates/zabbix7/zorka_messaging.yaml`, templates `Zorka messaging` and `Zorka messaging active`, with discovery per system, operation and destination.

## Limits

- Not covered: asynchronous sends with a `CompletionListener` (or ActiveMQ's `AsyncCallback`) are timed to the return of `send`, not to the broker's acknowledgement; `JMSConsumer#receiveBody*` (returns no message); durable subscription and consumer group names; the broker address (no JMS API gives it); transaction commit and rollback, acknowledgement failures and connection recovery; vendor APIs beside the JMS interfaces (Artemis core API, OpenWire, Qpid JMS, IBM MQ, WebLogic JMS internals); the broker side.
- Receives outside a trace give no per-message trace; a listener container's receive loop is covered by its listener's `process` trace.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group kafka](kafka.md)
- [Probe Group rabbit](rabbit.md)
- [Probe Group amqp](amqp.md)
- [Probe Group pulsar](pulsar.md)
