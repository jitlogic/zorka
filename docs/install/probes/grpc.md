---
layout: docs
title: "Probe Group grpc"
short: "grpc"
comment: "grpc-java servers and clients"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 30
---

The Probe Group `grpc` traces and counts gRPC calls of grpc-java, on the server and on the client side: every server
call is an `rpc` Span that continues the trace of the caller, every client call an `rpc` Span whose trace context
goes out in the request metadata. Module `libs/grpc` registers it; its Module Trigger is `io.grpc`, so it is created
when the application loads grpc-java (or list it in `modules`). Blocking, future, async and streaming stubs are traced
alike, on the Netty, OkHttp and in-process transports (e2e scenarios run on Netty), and Spring gRPC servers and
clients as well as hand-wired ones.

## Key and default

- Key `grpc.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `grpc.instrument = no` no gRPC Probe is registered and neither `rpc.client.duration` nor the gRPC series of `rpc.server.duration` are exported.
- The group needs the tracer: with `tracer = no` no gRPC Probe is registered either, because Spans and metrics are taken at the end of a call that the tracer follows from its start (Async Spans). The trace context is read from and written to the metadata only with `tracer.distributed = yes`, in the format of `tracer.propagation`. No data options and no obsolete keys.

## Libraries and Boot lines

- Library grpc-java (`grpc-api`, `grpc-core`) 1.28 to 1.84; the hooked classes and members have the same names on all of them. There is no `javax` or `jakarta` package in gRPC, so one Probe serves every Boot line.
- Boot lines 4.1 and 4.2: managed (grpc-java 1.84.1, with Spring gRPC 1.1); every other line: paired with the `grpc-java` row of the version table of the e2e line files.

## Probes

- Probe `GRPC_SERVER_CALL`: hooks `io.grpc.ServerCallHandler#startCall` in every class that implements it, only the outermost call of a thread (re-entry guard `grpc.server`, so wrapping server interceptors add nothing); begins the server Span of the call, keyed by the transport's `ServerCall`, continuing the trace context of the request metadata; an exception out of `startCall` ends it with that error.
- Probe `GRPC_SERVER_RESUME`: hooks `io.grpc.internal.ServerCallImpl$ServerStreamListenerImpl#messagesAvailable`, `#halfClosed` and `#onReady`; resumes the call on the application executor thread, so the service method and what it calls get a Call Tree under the server Span. That child Span may end after the server Span (a unary call closes inside `halfClosed`).
- Probe `GRPC_SERVER_CLOSE`: hooks `io.grpc.ServerCall#close(Status, Metadata)` in every subclass; ends the server Span with the status (wrapping calls are skipped, as only the transport's call holds the Span); does nothing for a call the client has cancelled.
- Probe `GRPC_SERVER_CLOSED`: hooks `io.grpc.internal.ServerCallImpl$ServerStreamListenerImpl#closed(Status)`; ends a call that ended without `close` with its non-OK status: a cancellation by the client, or DEADLINE_EXCEEDED when the call's deadline had expired (the server sees the client's cancel, not its own deadline). Nothing after `GRPC_SERVER_CLOSE`.
- Probe `GRPC_CLIENT_START`: hooks `io.grpc.ClientCall#start(Listener, Metadata)` in every subclass, only the outermost call of a thread (re-entry guard `grpc.client`, so forwarding calls of client interceptors add nothing); begins the client Span, keyed by the stub's listener, as a child of the current Span; takes the method from the first call that has a `method` field, following `delegate()` from the outermost call; writes the Span's trace context into the metadata. A real call that grpc-java starts later on another thread for a call made before name resolution completed (`DelayedClientCall`) is part of the Span begun already. An exception out of `start` ends the Span with that error.
- Probe `GRPC_CLIENT_CLOSE`: hooks `io.grpc.ClientCall$Listener#onClose(Status, Metadata)` in every subclass; ends the client Span with the status (listeners that wrap the stub's listener are skipped).

## Trace Types and attributes

- Trace Type `rpc`; technology attribute `rpc.system` (always `grpc`); attributes `rpc.service` (the full service name, for example `zorka.e2e.Echo`) and `rpc.method` (the method, `Say`), from the method's full name split at the last `/`; `rpc.grpc.status_code` (the status code, 0 to 16); `span.kind` (`SERVER` or `CLIENT`); `error.type` (the code name) on Spans that are errors; `zorka.links` when the application put a trace context of its own into the metadata; the agent attributes (`agent.attrs.*`, e.g. `local.service`, `host.name`, `process.pid`). Names are described in `install/common/names.md`.
- Errors: on the server UNKNOWN (2), DEADLINE_EXCEEDED (4), UNIMPLEMENTED (12), INTERNAL (13), UNAVAILABLE (14) and DATA_LOSS (15), as the OpenTelemetry conventions say; on the client every code but OK (0). NOT_FOUND on the server, for example, is not an error.

## Metrics

- Metric `rpc.server.duration` (seconds, one per server call, shared with the group `ejb`): Prometheus `rpc_server_duration_seconds` with labels `rpc_system` (`grpc`), `rpc_service`, `rpc_method` (and `error_type`, the code name, for errors); Zabbix keys `rpc.server.calls[{#SYSTEM},{#SERVICE},{#METHOD}]`, `rpc.server.errors`, `rpc.server.time`, `rpc.server.max`, `rpc.server.avg1`, `rpc.server.avg5`, `rpc.server.avg15`, `rpc.server.threads` and `rpc.server.discovery`, LLD macros `{#SYSTEM}`, `{#SERVICE}`, `{#METHOD}`. `rpc.server.threads` is not measured for this group and reads 0.
- Metric `rpc.client.duration` (seconds, one per client call): Prometheus `rpc_client_duration_seconds` with the same labels; Zabbix keys `rpc.client.calls[{#SYSTEM},{#SERVICE},{#METHOD}]`, `rpc.client.errors`, `rpc.client.time`, `rpc.client.max`, `rpc.client.avg1`, `rpc.client.avg5`, `rpc.client.avg15`, `rpc.client.threads` and `rpc.client.discovery`, the same LLD macros. `rpc.client.threads` is not measured for this group and reads 0.
- Each call is counted once, at the event that ended its Span, with the Span's duration.

## Template

- File `templates/zabbix7/zorka_grpc.yaml`; templates `Zorka grpc` and `Zorka grpc active`; items with the totals of `rpc.client` and discovery rules `rpc.client.discovery[]` (every statistic per gRPC method called) and `rpc.server.discovery[grpc]` (calls, errors and the 1-minute average per gRPC method served), both filtered to `{#SYSTEM}` = `grpc`.
- The totals of `rpc.server` are in `zorka_ejb.yaml` (the family's owner). Linking `Zorka ejb` and `Zorka grpc` to one host gives the `rpc.server` item prototypes twice (Zabbix refuses the second); link one of them on hosts that serve both.

## Limits

- Not covered: message sizes and counts per call, the time to the first message, `server.address` and `server.port` of client calls (a `ClientCall` does not expose the target), gRPC over servlet (`grpc-servlet`) and over WebSocket, grpc-kotlin coroutine and reactor-grpc stubs as such (their calls are traced through the grpc-java calls underneath).
- No message body, metadata value, status description or trailer is recorded.
- The trace context is written into the metadata before the application's client interceptors run. An interceptor that puts its own `traceparent` afterwards adds a second value; `Metadata.get` returns the last one, so the server continues the application's context, not the agent's.
- The client Span is a child of the Span current when the call starts; in a reactive application that depends on the hand-off of the reactive Probes, not on this group.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
