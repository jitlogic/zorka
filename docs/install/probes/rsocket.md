---
layout: docs
title: "Probe Group rsocket"
short: "rsocket"
comment: "RSocket requesters and responders (rsocket-core, Spring Messaging)"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 70
---

The Probe Group `rsocket` traces and counts RSocket requests of rsocket-core 1.1, on the requester and on the responder
side: every request-response, request-stream and fire-and-forget request a requester makes is an `rpc` Span, every
one a responder handles an `rpc` Span that continues the trace of the requester. The trace context travels in the
request's composite metadata. Module `libs/rsocket` registers it; its Module Triggers are `io.rsocket` and
`org.springframework.messaging.rsocket`, so it is created when the application loads rsocket-core or Spring's RSocket
support (or list it in `modules`). Requests over TCP are covered (e2e scenarios run Spring Boot's RSocket server and
`RSocketRequester`).

## Key and default

- Key `rsocket.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `rsocket.instrument = no` no RSocket Probe is registered and no RSocket series of `rpc.client.duration` or `rpc.server.duration` is exported. No data options and no obsolete keys.
- The group needs the tracer: with `tracer = no` no RSocket Probe is registered either, because Spans and metrics are taken at the end of a request that the tracer follows from its start (Async Spans). The trace context is read from and written to the metadata only with `tracer.distributed = yes`.

## Libraries and Boot lines

- Library rsocket-core 1.1 (1.1.3 to 1.1.5) with Spring Messaging (`spring-messaging`) 6.0 to 7.1; the hooked classes and members have the same names on all of them. There is no `javax` or `jakarta` package in RSocket, so one Probe serves every Boot line.
- Boot lines 3.0 to 4.2: managed (`spring-boot-starter-rsocket`).

## Probes

- Probe `RSOCKET_REQUEST_METADATA`: hooks `org.springframework.messaging.rsocket.MetadataEncoder#encodeEntries`, run when a Spring requester's request is subscribed, for composite metadata only; begins the requester Span as a child of the current Span with the route, and adds the Span's trace context to the metadata as one Zipkin tracing entry (`message/x.rsocket.tracing-zipkin.v0`, with a 128-bit trace id when the trace has one), whatever `tracer.propagation` says: it is the format both sides of RSocket understand. The entry is taken out of the encoder again when `encodeEntries` returns, so a request that is retried or subscribed again (which encodes the same encoder again) sends the context of its own new Span each time. A tracing entry, `traceparent`, `b3` or `uber-trace-id` entry the application added is left as it is and becomes a link of the Span. When `encodeEntries` throws (a metadata value no encoder can write), the Span ends as an error with that exception.
- Probe `RSOCKET_REQUEST`: hooks `subscribe` of `io.rsocket.core.RequestResponseRequesterMono`, `RequestStreamRequesterFlux` and `FireAndForgetRequesterMono`; takes over the Span `RSOCKET_REQUEST_METADATA` began for the same request (on the same thread, or by the span id in the request's tracing entry when rsocket-core subscribes on the connecting thread), or begins one for a request made without Spring; sets the interaction. When a request-response or stream publisher refuses its subscriber in `subscribe` (a payload too big for one frame, a second subscriber after the first request ended), the Span ends as an error. A second subscriber while the first request still runs leaves the first request's Span as it is and gets none.
- Probe `RSOCKET_REQUEST_BLOCK`: hooks `io.rsocket.core.FireAndForgetRequesterMono#block()` (also reached through `block(Duration)`), which sends the frame without `subscribe`; begins the Span as `RSOCKET_REQUEST` does.
- Probes `RSOCKET_REQUEST_CONNECT` and `RSOCKET_REQUEST_CONNECT_CANCEL`: hook `accept(RSocket, Throwable)` and `cancel()` of `io.rsocket.core.DefaultRSocketClient$FlattingInner`, which holds a Spring request's payload while the connection is being made (requesters built with `tcp()` or `transport()`). When the connection cannot be made, or the request is cancelled (also by `timeout()`) before it, no requester publisher is made: the Span `RSOCKET_REQUEST_METADATA` began, named by the span id in the held payload's tracing entry, ends, as an error with the connection's exception or without error for a cancel. A retry then encodes the request again and gets a Span of its own.
- Probe `RSOCKET_REQUEST_END`: hooks `handlePayload` (request-response), `handleComplete` and `cancel` of the requester publishers; ends the requester Span; a cancel is not an error.
- Probe `RSOCKET_REQUEST_ERROR`: hooks `handleError` and `handlePermitError` of the request-response and request-stream publishers; ends the requester Span with the error.
- Probe `RSOCKET_REQUEST_SENT`: hooks `io.rsocket.core.FireAndForgetRequesterMono#subscribe` and `#block()`; ends a fire-and-forget requester Span when the method returns: without error when its frame was handed to the connection, as an error when it was not (a closed connection, a payload too big, a failed send, a second subscriber; rsocket-core reports these to the subscriber and returns normally), or with the exception thrown out of the method (`block()` throws its failures).
- Probe `RSOCKET_REQUEST_FIRST_FRAME`: hooks `sendFirstPayload` of `io.rsocket.core.RequestResponseRequesterMono` and `RequestStreamRequesterFlux`; when it returns without its frame handed to the connection (a closed connection, a failed send), ends the requester Span as an error.
- Probe `RSOCKET_FRAME_SENT`: hooks `io.rsocket.core.SendUtils#sendReleasingPayload`; notes for the two Probes above whether the request's first frame went out, or the exception sending it threw.
- Probe `RSOCKET_RESPONDER_SUBSCRIBER`: hooks the constructors `(int, RequesterResponderSupport)` of `io.rsocket.core.RequestResponseResponderSubscriber` and `(int, long, RequesterResponderSupport)` of `RequestStreamResponderSubscriber`; remembers the subscriber of the request being dispatched on the thread.
- Probe `RSOCKET_RESPOND`: hooks `io.rsocket.core.RSocketResponder#requestResponse`, `#requestStream` and `#fireAndForget(Payload)`; begins the responder Span, keyed by that subscriber (by the dispatch for fire-and-forget), continuing the trace context of the request's metadata (the Zipkin tracing entry, or entries named `traceparent`, `b3`, `x-b3-*` or `uber-trace-id`, as rsocket-micrometer writes them); the route from the routing entry.
- Probe `RSOCKET_RESPONDER_DISPATCH`: hooks `io.rsocket.core.RSocketResponder#handleRequestResponse` and `#handleStream`; forgets a subscriber the dispatch did not use.
- Probe `RSOCKET_RESPONDER_FNF`: hooks `io.rsocket.core.RSocketResponder#handleFireAndForget`; a fire-and-forget request is answered by one subscriber shared by all requests, so its Span is the dispatch: it ends when `handleFireAndForget` returns, as an error when the handler failed during the dispatch.
- Probe `RSOCKET_RESPONDER_RESUME`: hooks `onSubscribe` of the three responder subscribers; the handler's work that runs while the subscriber requests (a Spring `@MessageMapping` method) gets a Call Tree in a child Span of the responder Span.
- Probe `RSOCKET_RESPONDER_END`: hooks `onNext(Payload)` (request-response), `onComplete` and `handleCancel` of the request-response and request-stream subscribers; ends the responder Span; a cancel by the requester is not an error.
- Probe `RSOCKET_RESPONDER_ERROR`: hooks `onError` of the three responder subscribers; ends the responder Span with the error.

## Trace Types and attributes

- Trace Type `rpc`; technology attribute `rpc.system` (always `rsocket`); attributes `rpc.method` (the route as sent, the first tag of the routing metadata), `rpc.rsocket.interaction` (`request_response`, `fire_and_forget` or `request_stream`), `span.kind` (`CLIENT` or `SERVER`), `error.type` (the exception class) on Spans that are errors (for a request that failed before its frame went out: the exception of the failed send, else the error the connection ended with, else `_OTHER` when rsocket-core gives the error only to the subscriber, as for a payload too big), `zorka.links` when the application put a trace context of its own into the metadata, and the agent attributes (`agent.attrs.*`, e.g. `local.service`, `host.name`, `process.pid`). `rpc.service` is not set. Names are described in `install/common/names.md`.

## Metrics

- Metric `rpc.server.duration` (seconds, one per request a responder handles, shared with the groups `ejb` and `grpc`): Prometheus `rpc_server_duration_seconds` with labels `rpc_system` (`rsocket`), `rpc_method` (the route) and, for errors, `error_type`; Zabbix keys `rpc.server.calls[{#SYSTEM},{#SERVICE},{#METHOD}]` (with an empty `{#SERVICE}`, e.g. `rpc.server.calls[rsocket,,echo]`), `rpc.server.errors`, `rpc.server.time`, `rpc.server.max`, `rpc.server.avg1`, `rpc.server.avg5`, `rpc.server.avg15`, `rpc.server.threads` and `rpc.server.discovery`, LLD macros `{#SYSTEM}`, `{#SERVICE}`, `{#METHOD}`. `rpc.server.threads` is not measured for this group and reads 0.
- Metric `rpc.client.duration` (seconds, one per request a requester makes, shared with the group `grpc`): Prometheus `rpc_client_duration_seconds` with the same labels; Zabbix keys `rpc.client.calls[{#SYSTEM},{#SERVICE},{#METHOD}]`, `rpc.client.errors`, `rpc.client.time`, `rpc.client.max`, `rpc.client.avg1`, `rpc.client.avg5`, `rpc.client.avg15`, `rpc.client.threads` and `rpc.client.discovery`, the same LLD macros. `rpc.client.threads` is not measured for this group and reads 0.
- Each request is counted once, at the event that ended its Span, with the Span's duration. Routes are names the application chooses: keep ids out of them (`@MessageMapping("order.{id}")` with ids filled in makes one series per id until `metrics.series.max`, after which new routes land in the overflow series).

## Template

- File `templates/zabbix7/zorka_rsocket.yaml`; templates `Zorka rsocket` and `Zorka rsocket active`; discovery rules `rpc.client.discovery[rsocket]` and `rpc.server.discovery[rsocket]` with calls, errors and the 1-minute average per route, filtered to `{#SYSTEM}` = `rsocket`.
- The totals of `rpc.client` are in `zorka_grpc.yaml`, those of `rpc.server` in `zorka_ejb.yaml` (the families' owners). Linking `Zorka rsocket` with `Zorka grpc` or `Zorka ejb` to one host gives the shared item prototypes twice (Zabbix refuses the second); link one of them on hosts that use both.

## Limits

- Not covered: request-channel and metadata-push, fragmented first frames (a request whose first frame is split gets no Span), leases, setup payloads and connection metrics (setup failures, active streams, time to the first item, payload sizes), RSocket over WebSocket, `spring-integration-rsocket` and Spring Security for RSocket.
- Only requests made through Spring's `RSocketRequester` with composite metadata carry the trace context; requests made with the rsocket-core API alone get a requester Span, but nothing is written into their metadata.
- Setup payloads: when a Spring requester is built with `setupRoute` or `setupMetadata`, Spring encodes the setup metadata with the same encoder type, so `RSOCKET_REQUEST_METADATA` begins a requester Span for it and adds a tracing entry to the SETUP frame. No request takes that Span over: it is never ended and expires (one per connection, counted by the tracer as an expired Span, not in `rpc.client.duration`).
- Requests that fail before their frame goes out are errors, but the exception is known only when rsocket-core throws it where the agent sees it (a failed send, a connection that cannot be made) or the connection ended with it; otherwise `error.type` is `_OTHER`.
- A Spring request whose data fails to encode after its metadata was encoded never reaches rsocket-core: its Span is not ended and expires, and a retry of it (`retry()` encodes the same encoder again) continues that Span instead of beginning its own. The same holds for a request whose tracing entry was the application's own (no entry of the agent names the Span) when its connection cannot be made.
- A request whose subscriber throws in `onSubscribe` (request-response and stream) leaves its Span open until it expires.
- A Spring request whose `Mono` is subscribed on two threads at the same time encodes one encoder concurrently while the agent adds and removes its tracing entry: one attempt may send the other's context, Spring's encoding may fail with `ConcurrentModificationException`, and a metadata entry of the application's own may be lost or sent twice. Subscribing one request's `Mono` again after the previous attempt has been encoded (`retry()`, `repeat()`) is not affected, also when the previous attempt's connection failed or it was cancelled while connecting; see above for a failed data encoding.
- A Spring requester whose metadata values are themselves asynchronous (a `Mono` passed to `metadata(...)`) gets a Span, but no context is written: Spring encodes a resolved copy of the entries.
- The fire-and-forget responder Span lasts as long as the dispatch: a handler that finishes asynchronously later is not timed, and its later errors are not recorded.
- No data, and no metadata but the route and the trace context, is recorded.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
