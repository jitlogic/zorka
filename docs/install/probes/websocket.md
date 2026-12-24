---
layout: docs
title: "Probe Group websocket"
short: "websocket"
comment: "Spring WebSocket, STOMP and Reactor Netty WebSocket servers"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 90
---

The Probe Group `websocket` traces every inbound WebSocket message of a server, on servlet stacks (Spring WebSocket,
with or without SockJS) and on Reactor Netty (Spring WebFlux), and every STOMP `@MessageMapping` dispatch, each as a
`websocket` trace with a Call Tree, and exports the number of open WebSocket sessions. The handshake stays the `http`
server Span of its request. Module `libs/websocket` registers it; its Module Triggers are
`org.springframework.web.socket`, `org.springframework.web.reactive.socket`, `org.springframework.messaging.simp` and
`reactor.netty.http.server`, so it is created when the application loads one of them (or list it in `modules`).

## Key and default

- Key `websocket.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `websocket.instrument = no` no WebSocket Probe is registered and `websocket.server.active_sessions` is not exported.
- With `tracer = no` only the session Probes (the gauge) and the upgrade Probe (which ends the WebFlux handshake Span) are registered; one INFO line says so. No data options and no obsolete keys. Traces shorter than `tracer.min.trace.time` are dropped, as for every regular trace.

## Libraries and Boot lines

- Libraries Spring WebSocket (`spring-websocket`) and Spring Messaging (`spring-messaging`) 6.0 to 7.1 on servlet containers (Tomcat, Jetty, Undertow), Spring WebFlux (`spring-webflux`) 6.0 to 7.1 and Reactor Netty (`reactor-netty-http`) 1.1 to 1.4; the hooked classes and members have the same names on all of them. They are Spring and Reactor Netty types, so there is no `javax` or `jakarta` pair: the containers' `jakarta.websocket` calls stay below Spring's adapters.
- Managed on every Boot line: 3.0 Spring 6.0.14 / Reactor Netty 1.1.13, 3.1 6.0.21 / 1.1.19, 3.2 6.1.15 / 1.1.24, 3.3 6.1.21 / 1.1.31, 3.4 6.2.15 / 1.2.13, 3.5 6.2.19 / 1.2.18, 4.0 and 4.1 7.0.12 / 1.3.10, 4.2 7.1.1 / 1.4.1.

## Probes

- Probe `WEBSOCKET_MESSAGE`: hooks `org.springframework.web.socket.WebSocketHandler#handleMessage(WebSocketSession, WebSocketMessage)` of every class that implements the interface, only the outermost call of a thread (re-entry guard `websocket.message`: the head of Spring's decorator chain); begins the trace with the path of the session's URI and the innermost handler (`getLastHandler()` of a decorator chain). A chain that ends in `SubProtocolWebSocketHandler` (a STOMP endpoint) is skipped: its frames are traced at their dispatch. `SockJsWebSocketHandler` (the SockJS WebSocket transport) is resolved through its SockJS session to the application's chain. Sessions of Spring's WebSocket clients are skipped (see Limits). An exception thrown out of the call is the trace's error.
- Probe `WEBSOCKET_MESSAGE_CAUGHT`: hooks `org.springframework.web.socket.handler.ExceptionWebSocketHandlerDecorator#tryCloseWithError`; Spring's default chain (`ExceptionWebSocketHandlerDecorator` around `LoggingWebSocketHandlerDecorator` around the application's handler) catches the handler's exception and closes the session with status 1011, so the caught exception is the error of the message's trace.
- Probe `WEBSOCKET_FRAME`: hooks `reactor.netty.http.server.WebsocketServerOperations#onInboundNext(ChannelHandlerContext, Object)` (guard `websocket.message`); a text, binary or continuation frame begins the trace with the path of the WebSocket's URI; close, ping and pong frames are not traced.
- Probe `WEBSOCKET_STOMP`: hooks `org.springframework.messaging.simp.annotation.support.SimpAnnotationMethodMessageHandler#handleMatch` (the typed method and its bridge, guard `websocket.stomp`), which runs every `@MessageMapping` and `@SubscribeMapping` dispatch on the inbound channel's thread; begins the trace with the STOMP destination and the handler method.
- Probe `WEBSOCKET_STOMP_ERROR`: hooks `org.springframework.messaging.handler.invocation.AbstractMethodMessageHandler#processHandlerMethodException`; inside a STOMP dispatch trace, the handler method's exception is the trace's error.
- Probe `WEBSOCKET_UPGRADE`: hooks `org.springframework.web.reactive.socket.server.RequestUpgradeStrategy#upgrade(ServerWebExchange, …)` of every implementation; ends the exchange's WebFlux server Span with status 101 (once: a later terminal event of the request adds nothing), because the upgrade's publisher completes only when the session ends.
- Probes `WEBSOCKET_SESSION` and `WEBSOCKET_REACTIVE_SESSION`: hook the outermost `WebSocketHandler#afterConnectionEstablished(WebSocketSession)` (guard `websocket.session`) and the constructor of `org.springframework.web.reactive.socket.adapter.AbstractWebSocketSession`; each tracks the new session for the gauge; sessions of Spring's WebSocket clients are dropped at the next collection.

## Trace Types and attributes

- Trace Type `websocket` (a regular trace, begun on the thread that handles the message); attributes `component` (`websocket`), `thread.id`, `thread.name` and the agent attributes (`agent.attrs.*`) as on every trace, `span.kind` (`COMPONENT`, with `tracer.distributed = yes`), `url.path` (servlet and Reactor Netty messages: the path of the handshake URI, without the query; a SockJS session without its last three segments `/{server}/{session}/{transport}`), `messaging.destination.name` (STOMP dispatches: the destination, for example `/app/greet`), `code.function.name` (servlet messages: the innermost handler's class and `.handleMessage`; STOMP: the controller's class and method); for an error `error.type` (the exception's class name), and the trace is an error. Names are described in `install/common/names.md`.
- A SockJS message over an HTTP transport (`xhr_send`) runs inside the `http` server Span of its request, where its trace is a nested `websocket` Span (with `tracer.distributed = yes` a child of that server Span, in its Trace).

## Metrics

- Metric `websocket.server.active_sessions` (a gauge, unit `{session}`, no labels): the servlet and reactive WebSocket sessions that are open at each collection; Prometheus `websocket_server_active_sessions`; Zabbix key `websocket.sessions.value`. Sessions are tracked weakly when they open (a SockJS session over WebSocket once), and a session leaves the count at the first collection after it closed or was garbage collected.
- At most 100,000 sessions are tracked at once; further sessions are not counted and the agent logs one warning.

## Template

- File `templates/zabbix7/zorka_websocket.yaml`; templates `Zorka websocket` and `Zorka websocket active`; one item, `websocket.sessions.value[]`, the open sessions; no discovery rule.

## Limits

- On Reactor Netty a trace covers only the synchronous processing of its frame on the event loop; work after a thread hop or a queued delivery (a `receive()` subscriber without demand, `publishOn`) is not in it. Spring's other reactive adapters (servlet containers, Undertow) are counted by the gauge but get no per-message trace.
- STOMP frames that reach no annotated handler (CONNECT, a plain SUBSCRIBE, heartbeats, frames sent to the broker), `ChannelInterceptor`s and broker-relay availability are not traced; no trace context is read from STOMP native headers and message traces are not linked to the handshake trace.
- Outbound messages (`sendMessage`, reactive `send`, `@SendTo` broadcasts, the broker relay), WebSocket, STOMP and SockJS clients, gRPC or RSocket over WebSocket and Spring Integration WebSocket adapters are not covered. There are no message, byte, session-age, close-code or failed-upgrade metrics and no per-endpoint gauge.
- Client sessions are told from server ones by their handshake data: a servlet-stack server session has the request's mandatory `Sec-WebSocket-Version` header, which Spring removes from a client's headers; a reactive server session has a remote address, a client's has none. One exception: reactive server sessions without a remote address (a Unix domain socket) are not counted.
- Message payloads, STOMP headers other than the destination, close reasons and session ids are never read into a trace. No handler, session, channel or publisher is wrapped and no decorator or interceptor is added.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
