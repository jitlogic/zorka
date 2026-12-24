---
layout: docs
title: "Probe Group integration"
short: "integration"
comment: "Spring Integration: handlers, inbound messages, pollers and gateways"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 41
---

The Probe Group `integration` traces and counts what a Spring Integration application does with its messages: every
message handler, every message-driven inbound message, every poll that found a message and every call of a messaging
gateway interface is one `integration` Span. Empty polls are counted but leave no trace, and a gateway call without a
reply in time is an error. Module `spring/integration` registers the group; its Module Trigger is
`org.springframework.integration`, so it is created when the application loads Spring Integration (or list it in
`modules`).

## Key and default

- Key `integration.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `integration.instrument = no` none of its Probes is registered and its three metrics are not exported. No data options and no obsolete keys.
- With `tracer = no` the Probes are registered for the metrics only, and `SI_INBOUND`, which has none, is not. The trace context of incoming messages is read only with `tracer.distributed = yes`.

## Libraries and Boot lines

- Library spring-integration-core, versions 6.0 to 7.2, with any adapter module: the hooks are in the abstract classes of the core that all adapters, handlers and gateways extend. Their members are the same on all of these versions and have no `javax` or `jakarta` variant.
- Managed by Spring Boot on every Boot line, 3.0 to 4.2.
- Tested adapters: the message-driven inbound and the outbound adapters of Kafka, RabbitMQ (AMQP 0-9-1), JMS (ActiveMQ Artemis) and MQTT (Eclipse Paho v3) on Boot lines 3.0 to 4.2; the MQTT adapters of the HiveMQ client on 4.2, the first line that has them.

## Probes

- Probe `SI_HANDLER`: hooks `org.springframework.integration.handler.AbstractMessageHandler#handleMessage(Message)`; records a Span and a call of `integration.handler.duration` for every handler. A handler that is called by another one on the same thread is its child.
- Probe `SI_INBOUND`: hooks `org.springframework.integration.endpoint.MessageProducerSupport#sendMessage(Message)`, the way message-driven adapters pass on what they received; records a Root Span, only outside a trace.
- Probe `SI_INBOUND_GATEWAY`: hooks `send(Object)`, `sendAndReceive(Object)` and `sendAndReceiveMessage(Object)` of `org.springframework.integration.gateway.MessagingGatewaySupport`, the base of inbound gateways and of the JMS message-driven adapter; records a Root Span, only outside a trace, and the reply timeout. The reactive exchange method is not hooked (see Limits).
- Probe `SI_GATEWAY`: hooks `org.springframework.integration.gateway.GatewayProxyFactoryBean#invoke(MethodInvocation)`, a call of a method of a gateway interface (`@MessagingGateway`); records a Span and the reply timeout. `toString()` and the other methods of `Object` are not recorded.
- Probe `SI_POLL`: hooks `org.springframework.integration.endpoint.AbstractPollingEndpoint#pollForMessage()`, one attempt to receive a message with the handling of it; counts the poll and keeps the Span of one that found a message or failed.

## Trace Types and attributes

- Trace Type `integration`; attributes `integration.endpoint` (the name of the component: the endpoint id or bean name) and `integration.component.type` (the type Spring Integration gives it, such as `service-activator`, `transformer`, `message-producer` or `file:inbound-channel-adapter`; `gateway` for a gateway interface). A component without a name or type leaves the attribute out: a message-driven adapter of the application that does not name its type has none with Spring Integration 6.0.
- Gateway Span: also `code.function.name`, the gateway interface and the method.
- On an exception `error.type` is the class of its root cause (Spring Integration wraps what a handler throws) and the Span has the error mark. A reply timeout has `error.type` `reply_timeout`: no reply (`null`) from a gateway method that returns a value or from an inbound gateway that waits for one, or a `MessageTimeoutException` among the causes.
- An inbound message that starts a trace continues the context in its headers (`traceparent`, `b3`, `x-b3-*`, `uber-trace-id`, as text or bytes). Inside another Span (the listener Span of a messaging client, a server request) there is no inbound Span: the handlers are children of that Span, and a reply timeout marks it as an error.
- `span.kind` is set with distributed tracing: `CONSUMER` for inbound Spans, `COMPONENT` for the others. Every Span carries the agent attributes (`agent.attrs.*`). Names are described in `install/common/names.md`.

## Metrics

- Metric `integration.handler.duration` (seconds, one per handler call): Prometheus `integration_handler_duration_seconds_count`, `_sum` and the other series of the histogram with labels `integration_endpoint` and, for failed calls, `error_type`. Zabbix keys `integration.handler.calls[{#ENDPOINT}]`, `integration.handler.errors`, `integration.handler.time`, `integration.handler.max`, `integration.handler.avg1`, `integration.handler.avg5`, `integration.handler.avg15`, `integration.handler.threads` with the same argument, and `integration.handler.discovery`, LLD macro `{#ENDPOINT}`. `integration.handler.threads` is not measured for this group and reads 0.
- Metric `integration.poll.count` (polls that did not fail, a counter): Prometheus `integration_poll_count_total` with labels `integration_endpoint` and `integration_poll_result` (`empty` or `messages`). Zabbix keys `integration.poll.count[{#ENDPOINT},{#RESULT}]` and `integration.poll.discovery`, LLD macros `{#ENDPOINT}`, `{#RESULT}`.
- Metric `integration.gateway.timeouts` (gateway calls without a reply in time, a counter): Prometheus `integration_gateway_timeouts_total` with label `integration_endpoint`. Zabbix keys `integration.gateway.count[{#ENDPOINT}]` and `integration.gateway.discovery`, LLD macro `{#ENDPOINT}`. A gateway has no series before its first timeout.
- Without arguments the keys sum all endpoints, such as `integration.handler.calls[]`.

## Template

- File `templates/zabbix7/zorka_integration.yaml`; templates `Zorka integration` and `Zorka integration active`; items with the totals of the three families, and one discovery rule per family: `integration.handler.discovery[]` with every statistic per endpoint, `integration.poll.discovery[]` with the polls per endpoint and result, `integration.gateway.discovery[]` with the reply timeouts per gateway.

## Limits

- The Span of a gateway method that returns a `Future`, `CompletableFuture` or `Mono` ends when the call returns; a reply that is late or never comes is not seen.
- A gateway method with a return type that may well return `null` (an optional reply, a method that only receives) counts as a reply timeout when it does.
- Not traced: reactive handlers (`AbstractReactiveMessageHandler`), and a `MessageHandler` that does not extend `AbstractMessageHandler`, such as a lambda given to `handle(...)` of the DSL. A `GenericHandler` lambda or a bean method is traced.
- Not traced: the exchange of an inbound gateway that takes its reply through `MessagingGatewaySupport#sendAndReceiveMessageReactive`, which gets no inbound Span and no reply timeout count: the WebFlux and RSocket inbound gateways when a reply is expected, and the gRPC inbound gateway (Spring Integration 7.1 on) always. WebFlux and RSocket requests without a reply go through `send` and are traced.
- Handlers behind an executor or a queue channel run on another thread and start a trace of their own, for a queue channel that of the poll (`PollingConsumer`). The trace context is not carried over between the threads.
- A poll starts its own trace; a trace context in the headers of the message it found is not read.
- With `maxMessagesPerPoll` other than 1, one run of the poller makes several polls, and the last one is usually empty and counted as such.
- The duration of a handler includes the handlers it calls on the same thread.
- When a message-driven adapter has an error channel, Spring Integration keeps the exception of the flow to itself: the inbound Span ends without an error, the Span of the failed handler has it.
- Names of anonymous endpoints are made by Spring; give endpoints an `id` to get readable names and series that stay the same.
- No trace header is written into messages; the Probes of the messaging client under an outbound adapter (`kafka`, `rabbit`, `jms`, …) write theirs into the outgoing message.
- The agent writes no trace context into MQTT messages, so an inbound MQTT message starts a new trace: always with MQTT 3.1.1, and with MQTT 5 unless the adapter maps a user property such as `traceparent` to a message header, whose trace is then continued. The default header mapping of the Paho v5 adapter depends on the Spring Integration release: 6.x and the first releases of 7.0 and 7.1 map all user properties, later ones only those the application names.
- A flow that copies the headers of an inbound message to an outbound adapter also forwards its `traceparent`: a trace header already there is never overwritten, so the publish Span of the client links to it instead of writing its own, and the consumer continues the forwarded context.
- The tracer records the message of an exception, which can quote a payload; `tracer.exception.message.exclude` leaves the messages of exception classes out.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group mail](mail.md)
- [Probe Group camel](camel.md)
- [Probe Group cloud](cloud.md)
