/**
 * A fake WebSocket application on the fakes of spring-websocket, spring-webflux's reactive sessions,
 * spring-messaging's STOMP dispatch and Reactor Netty's WebSocket operations, under their real names, loaded and
 * instrumented by {@code TransformingLoader}: {@link com.example.websocket.WebSocketScenarios} drives sessions,
 * messages, frames and STOMP dispatches the way the containers and Spring do.
 */
package com.example.websocket;
