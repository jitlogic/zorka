---
layout: docs
title: "Spring Framework"
short: "Spring"
comment: "5.x"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 40
doc-idx-3: 40
---

Spring support is provided by Modules `libs/spring` and `libs/spring5` distributed with zorka agent. The hooks of
Spring 5, 6 and 7 are always registered. The Modules provide monitoring of the following Spring components:

* Spring Web MVC - the route, handler method, resolved exception and view render of a request, as attributes of the
`http` server Span (Module `http/spring-mvc`, see [http.server](../probes/http.server.md));

* Bodies read and written by Spring MVC message converters and WebFlux and `WebClient` codecs: Module
`http/spring-codec`, described on the Probe Group page [http.codec](../probes/http.codec.md);

* Spring HTTP client - `RestTemplate` and `RestClient` requests: Module `http/spring-client`, described on the
Probe Group page [http.client](../probes/http.client.md);

* Spring AI - chat and embedding model calls: Module `libs/springai`, described on the Probe Group page
[ai](../probes/ai.md);

* Spring AMQP - RabbitMQ sends and listener deliveries: Module `messaging/rabbit`, described on the Probe Group page
[rabbit](../probes/rabbit.md);

### Basic agent configuration

Module `libs/spring` is created automatically when Spring classes are loaded (its Module Trigger is
`org.springframework`). It creates Module `libs/spring5`, which has no hooks of its own any more. The `spring.version` setting
is obsolete: the agent ignores it and logs one warning when it is set. To create it explicitly, list it in `modules`, eg:

    modules = init, apache/tomcat, libs/spring

This will enable statistics collection, tracing (if tracer is enabled).

### Tracing Spring Applications

Tracing for Spring components is enabled automatically when tracer is enabled. For most of instrumented
method it just adds some additional attributes, for speciic methods (eg. HTTP clients) it
defines new traces (in addition to collecting attributes).

![Sample trace with Spring-specific attributes](/screenshots/SPRING_TRACE.png)

### Configuration options for Spring

The following spring-related properties in `zorka.properties` can be set (along with default values):

* `spring.version` - obsolete, ignored (one warning when set): the hooks of Spring 5, 6 and 7 are always registered;

* `spring.trace` - obsolete, ignored (one warning when set): only the RabbitMQ Probes read it, which are the Probe
Group [rabbit](../probes/rabbit.md) now, switched by `rabbit.instrument`;

* `spring.trace.time` - obsolete, ignored (the agent logs a warning when it is set): no Probe of Module `libs/spring5`
reads it any more;

* `spring.stats` - obsolete, ignored (one warning when set), as `spring.trace`;

* `spring.stats.mbean` - obsolete: Spring statistics are the metrics `http.client.request.duration`,
`messaging.client.operation.duration` and `messaging.process.duration`; the agent
logs a warning when the key is set;

* Spring Web MVC belongs to the Probe Group [http.server](../probes/http.server.md) and the Spring
HTTP client (`RestTemplate`, `RestClient`; Module `http/spring-client`) to [http.client](../probes/http.client.md); they
are switched by `http.server.instrument` and `http.client.instrument`, and traced following `http.trace` and
`http.trace.time`;

