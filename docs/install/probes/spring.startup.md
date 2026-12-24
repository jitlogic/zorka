---
layout: docs
title: "Probe Group spring.startup"
short: "spring.startup"
comment: "Spring Boot: one trace of each application startup"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 85
---

The Optional Probe Group `spring.startup` traces the startup of a Spring Boot application: each
`SpringApplication.run` is one `startup` Span with the Call Tree of the startup, so that slow beans, schema migrations
and startup I/O show. Module `spring/startup` registers it; its Module Trigger is `org.springframework.boot`, so it is
created when the application loads Spring Boot (or list it in `modules`).

## Key and default

- Key `spring.startup.instrument`, default no; optional: yes, so `instrument.optional` applies: yes. `instrument.optional = yes` turns the group on unless `spring.startup.instrument = no` is set. The group has no data options and no obsolete keys.
- It needs `tracer = yes`; with `tracer = no` nothing is registered.
- The Span is always kept, whatever `tracer.min.trace.time` says.
- To diagnose a slow startup, switch the group on and raise the record bound, for example `tracer.max.trace.records = 100000`, see Limits.

## Libraries and Boot lines

- Spring Boot (`org.springframework.boot:spring-boot`) 3.0.13 to 4.2.1, managed on all 9 Boot lines 3.0 to 4.2. The hooked method is the same on all of them and has no `javax` or `jakarta` type.

## Probes

- Probe `SPRING_STARTUP`: hooks `org.springframework.boot.SpringApplication#run(String...)`, which the static `SpringApplication.run` methods and `SpringApplicationBuilder` call; begins the `startup` Span at the start of the run and ends it when the run returns or throws, runners included.
- A run inside another run on the same thread (the bootstrap context of Spring Cloud) gets no Span of its own: it is a method call in the Call Tree of the outer one. Runs one after another, such as a parent and a child of `SpringApplicationBuilder`, are one Span each.

## Trace Types and attributes

- Trace Type `startup`; no technology attribute. Attribute `service.name`: the property `spring.application.name` of the started application; when it is missing or blank, and when the startup fails, the simple name of the main class; absent when there is neither. Names are described in `install/common/names.md`.
- A startup that fails has the error mark and the exception that `run` threw.
- While the group is on, Spans of other groups made on the thread that runs `SpringApplication.run` are children of the `startup` Span, for example the `db` Spans of schema initialisation.

## Metrics

- None: the group has no metrics.

## Template

- None: without metrics there is no Zabbix template.

## Limits

- The Call Tree is bounded by the global `tracer.max.trace.records` (default 4096), which a real application can use up before its own beans are created; calls past the bound are missing. Raise it, for example to 100000, while diagnosing a startup; it applies to all traces.
- The Call Tree holds what the tracer records: public methods, without constructors, getters, setters and common methods such as `toString`. A slow `@PostConstruct` method that is not public is therefore not named; its time shows in the call of Spring that runs it.
- Methods shorter than `tracer.min.method.time` are left out, as are classes excluded from the tracer (`tracer.exclude`, `.ztx` files), see [tracer](../common/tracer.md). Lambda and hidden classes are not traced.
- The Call Tree holds the thread that runs `SpringApplication.run` only: beans that are initialised on other threads are not in it.
- The trace of a startup failure that ends the JVM at once is sent while the JVM exits, within the limits of § Exit of the JVM in [tracer](../common/tracer.md). A JVM that is killed or halted (SIGKILL, `Runtime.halt`) loses it.
- A run abandoned on purpose (`SpringApplication$AbandonedRunException`, thrown for tools such as AOT processing) gives no `startup` Span; Spans of other groups that ended during it are already sent.
- Not covered: Spring Boot 2 is not tested; native images run no agent.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
