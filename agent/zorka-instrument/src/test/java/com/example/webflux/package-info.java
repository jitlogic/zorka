/**
 * A fake WebFlux application on the fakes of Reactor Netty, reactor-core and spring-web(flux) under their real
 * names, loaded and instrumented by {@code TransformingLoader}: {@link com.example.webflux.WebFluxScenarios} drives
 * a request the way Reactor Netty and Spring do (operations object, inbound head, exchange, mapping, handler
 * adapter, exception handlers, terminal callbacks).
 */
package com.example.webflux;
