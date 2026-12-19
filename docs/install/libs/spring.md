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

* Spring Web MVC - handler (controller) invocations (trace attributes, statistics);

* Spring HTTP client - `RestTemplate` requests (trace attributes, statistics);

* Spring AMQP - RabbitMQ sends and receives (trace attributes, statistics);

### Basic agent configuration

Module `libs/spring` is created automatically when Spring classes are loaded (its Module Trigger is
`org.springframework`). It creates Module `libs/spring5`, which registers the hooks. The `spring.version` setting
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

* `spring.trace = ${tracer}` - enables or disables tracing and basic trace attributes for instrumented
methods from Spring library;

* `spring.trace.time = ${tracer.min.trace.time}` - minimum execution time for traced spring methods to be
submitted as separate trace;

* `spring.stats = yes` - enables or disables statistics collection for Spring;

* `spring.stats.mbean = zorka:type=ZorkaStats,name=Spring` - mbean name for Spring statistics generated
by zorka agent (NOT changing its default value is strongly recommended);

* `spring.instrument.all = yes` - default for `spring.instrument.*` options below;

* `spring.instrument.invocable.handler = ${spring.instrument.all}` - enables instrumenting of Spring Web MVC
handler invocations;

* `spring.http.client = yes` - enables instrumenting of Spring HTTP client (`RestTemplate`);

* `spring.http.client.trace = ${tracer}` - enables tracing of Spring HTTP client requests;

* `spring.http.client.trace.time = ${tracer.min.trace.time}` - minimum execution time for traced requests;

* `spring.amqp.rabbit = yes` - enables instrumenting of Spring AMQP (RabbitMQ) sends and receives;

