# Zorka traces in Micrometer Tracing: design

Status: **accepted by the user on 2026-12-25**, in round 2 (Q1 a, Q2 a, Q3 yes, Q4 yes). No open questions.

Nothing of it is implemented. It covers the tracer, the Spring Adapter of the Embedded Agent and what crosses between them. The
Standalone Agent does not change.

**What the user decided in round 2** (2026-12-25)

| Question | Decision | Where |
|---|---|---|
| Q1 | mode `zorka` is the default when only `zorka=true` is set | § 1 |
| Q2 | above 0 ms, own spans of a dropped request may arrive without their parent; the guide says so and names Spring's sampling as the way to less volume | point 7, § 14 |
| Q3 | excluded requests are not exported, and Spring's spans stay where a Probe Group is off; SQL text and URLs as in zico, with a list of attributes to leave out; `tracer.output.zipkin` off beside Micrometer Tracing; WebFlux with `limited` as it is, the guide recommends `auto` | points 6, 4, 15, 10 |
| Q4 | the design as a whole, with its seven parts and the examples marked "not run" | § 14 |

Where a statement comes from:

| Mark | Meaning |
|---|---|
| F, F 1, F limit 1 | findings of the prototype `PROTO-SPANS`: Boot 3.5.16 and 4.2.1, Brave and OTel, servlet and WebFlux, run |
| H, G, G 5 | small programs against Micrometer Tracing 1.5.12 (Boot 3.5) and 1.8.1 (Boot 4.2), both bridges, without Boot and Agent, run. G is the variant of this design, with its scenario |
| read | read in source or class files, not run |
| not run | derived; becomes a test of `TRACING` |

"Span" is Zorka's, "span" is Micrometer's. **Own** spans are the application's: `@Observed`, `@NewSpan`, `Observation`,
`Tracer`. **Built-in** ones come from Spring's or a library's instrumentation. "Bridge" alone means the calls between Agent
and Adapter; the Micrometer bridges are "Brave" and "OTel". `<reserved>.` stands for the prefix `zorka.adapter.`
of the Agent design (its § 4).

**What the first review changed**

| Subject | First draft | Now |
|---|---|---|
| Spring's spans enriched with Zorka's attributes | default mode | dropped: no enrichment, no matching. Spring's spans, Zorka's, or both side by side |
| Names of Zorka's spans | OpenTelemetry in `zorka`, Spring's where a span was enriched | OpenTelemetry only |
| `tracer.min.trace.time` (R1) | not applied to Micrometer Tracing | applied, by the tracer's own rule (§ 5) |
| Servlet span reported later, with Spring's end time (R2) | in the default mode | gone |
| `zorka`: excluded requests; calls no Probe claims (R3) | not exported; get a plain span | not exported; if a Probe Group is off, Spring's span stays |
| Attributes sent (R4), `tracer.output.zipkin` (R5), WebFlux with `limited` (R6) | as in §§ 2, 5, 7 | unchanged |
| Expired Async Span | exported with an event | not exported, as in zico |

## 1. Overview

```
 application thread
   Probe ──> tracer ───────────────────────────────> outputs of the Agent: zico, Embedded zico, ...   (every kept Span)
               │  ▲
     begin,    │  │ ids
     end ...   ▼  │                                                          bridge (JDK types only)
 ─────────────────┼──────────────────────────────────────────────────────────────────────────────────
             Spring Adapter            suppressor <── ObservationRegistry <── Spring's and own observations
               │                    (mode zorka only)        │
               ▼                                             ▼ Boot's handlers
             Micrometer Tracing: Tracer, Propagator ──> sampler ──> Brave or OTel ──> exporter
```

`<reserved>.traces.mode` answers two questions, independent of each other:

| Mode | Zorka's Spans exported | Spring's built-in spans | What the user sees |
|---|---|---|---|
| `zorka` (default) | yes | suppressed | requests, calls, queries and annotated methods under OpenTelemetry names |
| `spring` | no | as without Zorka | nothing changes |
| `both` | yes | as without Zorka | both; work that both know is there twice |

- Own spans are exported in every mode, in the same trace.
- Micrometer's propagation writes the trace headers in every mode.
- zico gets every kept Span in every mode, with the trace ID of the exporter.
- **Default `zorka`** (the user's decision). Reason: whoever sets `zorka=true` wants Zorka's data, and with
  Micrometer Tracing as the only output `spring` would give none. Its price is that trace dashboards made for Spring's names stop
  working. Rejected: `both`, as nobody expects double spans without asking for them.

**Why Spring's spans are not enriched.** Joining a Span with Spring's span needs a table of 30 rows (which Span meets
which observation, in which order), extra hooks in the Modules and a delayed end of Spring's span, all to be kept up per Boot
line. Its gain was Spring's names with Zorka's queries beneath and no duplicates.

## 2. Spans of Zorka in Micrometer Tracing

### Point 4: live spans

- **Choice.** Every Span gets a live span at its begin and ends it itself. Same trace ID and span ID in zico and in the
  exporter. Parent: the thread's current span, else the one captured at the hand-off, else that of the parent Span. A server
  or consumer Span takes its parent from the inbound header, through `Propagator.extract`. While a frame is in the Span, the
  span is the current one.
- **Reason.** Own spans that start inside, and headers sent to other services, need a parent that exists (F 1, F 4, G 1–2). The
  Span no longer waits for Spring, so a request that Spring does not observe, or a query before Spring's filter, is exported
  like any other (F limits 4 and 5 are gone).
- **`async` Spans** are not exported; their children hang under the nearest exported span. So parents differ in one respect: in
  zico a Span's parent is the nearest Zorka Span, which knows no `@Observed` span in between.
- **When `begin` is called.** At the end of the Probe's entry chain, or earlier when a processor of the chain needs the
  context (`dtraceInput`, `injectContext`, `asyncInject`): only then kind and carrier are known, and an excluded request has
  left the chain. The start time stays that of the Probe.
- **Rejected.** An ordinary output of the tracer that makes spans from finished Spans. It would need no change of the tracer,
  but Micrometer's API cannot give a span a chosen ID (`Span.Builder`, read), so headers and own spans would name parents that
  are never exported, in every trace.

Kind and name follow the OpenTelemetry rules where they exist. The kind is fixed at the begin, the name is set at the end.

| Trace Type | Kind | Name | If the attribute is missing |
|---|---|---|---|
| `http` server, client | `SERVER`, `CLIENT` | `{http.request.method} {http.route}`; client: the method | the method |
| `db` | `CLIENT` | `{db.operation.name} {db.collection.name}` | the operation, then `db.system.name` |
| `messaging` | send `PRODUCER`, process `CONSUMER`, receive and settle `CLIENT` | `{messaging.operation.name} {messaging.destination.name}` | the operation |
| `rpc` | `SERVER`, `CLIENT` | `rpc.method` | `rpc.system` |
| `job` | none | `job.step.name`, else `job.name` | `job` |
| `graphql` | none | `{graphql.operation.type} {graphql.operation.name}` | the type |
| `app` | none | `app.operation` | `app` |
| others | `mail` `CLIENT`, else none | the attribute zico shows for the type | the Trace Type |

**Attributes** are those zico gets, under the same names (`docs/install/names.md`), never Spring's. Left out: `host.name`,
`process.pid`, `component`, `span.kind`, `thread.id`, `thread.name`, which the exporter's resource or the span says. Values are
cut after 2048 characters. SQL text and URLs go to the tracing backend exactly as zico gets them;
`<reserved>.traces.attributes.exclude` lists names to leave out, for example `db.query.text`.

### Point 1: trace ID

- **Choice.** Micrometer Tracing creates it; the Span takes trace ID, parent ID and span ID from the answer of `begin`. Ids are
  kept as Micrometer prints them, 16 or 32 digits. Jobs and messages without a request get a new trace the same way. Mode
  `spring`: § 4.
- **Reason.** Spring's sampler decides on these ids, and headers and own spans use them. G 1–4: one trace ID with and without
  inbound header.
- **Brave / OTel.** An inbound 64-bit ID stays 16 digits on Brave and becomes 32 digits with leading zeros on OTel, also in
  the headers it sends (H). Both sides of one application agree; two applications with different bridges show two spellings.
- **Rejected.** Zorka's ids lead: takes the sampling decision away from Spring. Rewriting ids in zico afterwards: nested Spans
  are submitted before their parent.

### Points 2 and 3: matching and enrichment

- **Choice.** None. No Span takes over a span of Spring's, and nothing is written to one. In `both`, Micrometer's own rules for
  parents place the two kinds:

| Case | Result (G 3, 4) |
|---|---|
| Request without a trace header | Spring's server span is a child of Zorka's |
| Request with one | both are children of the caller's span: Spring reads the header itself |
| `RestClient` | Spring's client span, and below it Zorka's; the header names Spring's |
| Query, own span | below the innermost current span |

- **Reason.** § 1. The user accepts double spans by choosing `both`.
- **Rejected.** Making Zorka's server span wait for Spring's, so that the two always nest: this is the first half of matching
  again.

## 3. Mode `zorka`

### Point 6: suppression

- **Choice.** One observation handler of the Adapter, the **suppressor**, stands before Boot's tracing handlers and takes the
  built-in observations. It makes no span and writes no header. It sets a `TracingContext` with the thread's current span, which
  may be none, and opens a scope only if there is one. All other observations go to Boot's handlers as before.
- **Only where Zorka has Spans instead.** An entry of the list (§ 6) names its Probe Group. If that group makes no Spans
  (switched off, or `http.trace=false`), the entry is not suppressed and Spring's span stays, with its header. Entries without
  a Probe Group, like Security, have no Span to replace them; they are always suppressed. Known once, when the Adapter
  registers.
- **Reason.** F ran a suppressor at this place with web, clients and Security in the real Boot grouping: no built-in span, no
  orphan, all of Spring's metrics. The simpler one of this design ran in G 1, 2 and 10, with meters. Micrometer's meter handler
  needs the `TracingContext` (F); exemplars and MDC take its span, so they name one that exists.
- **Headers.** The Agent's places of injection write them (point 9). A call that its Probe misses although the group is on
  carries none (§ 14, limits).
- **Requests excluded by `http.trace.exclude`** have no Span and are not exported. Own spans in them start their own traces, as
  Zorka's Spans do in zico.
- **3.5 / 4.x.** The handler grouping differs, the place does not: `TracingObservationHandler` with highest precedence. It is
  not a subclass of a Boot handler, so Boot's `@ConditionalOnMissingBean` handlers stay (F limit 2).
- **Rejected.** `SpanExportingPredicate`: orphans in every scenario (F). `ObservationPredicate` or
  `management.observations.enable.*`: lose metrics, headers and inbound context (F). Asking per call whether a Span will come:
  matching again.

## 4. Modes `spring` and `both`, no Micrometer Tracing

### Point 13: mode `spring`

- **Choice.** The Adapter makes no span, writes no attribute and no header, and Micrometer Tracing is not an output of the
  tracer. If another output runs the tracer, the Adapter registers with the state `IDS_ONLY` (§ 10) and
  supplies only ids; otherwise it registers nothing.
- **Ids.** A Span that begins while a span is current takes its trace ID. The server Span begins before Spring's: one plain
  handler outside Boot's groups passes trace ID and parent ID on when a receiver observation starts, and the outermost Span of
  the thread takes them if its ids were not used yet. The hand-off of a WebFlux server Span to its handler thread is no use in
  this sense. A Span that needs ids before that (a query in a valve) uses those of the inbound header, or new ones: zico's
  trace remains whole but has another trace ID.
- **Reason.** One trace ID on both sides without matching. F took ids this way in its part P1, WebFlux included; mode
  `spring` itself was not run.
- **Rejected.** The suppressor: nothing may change here.

### zico across services, in `spring` and `both`

The header of an outgoing call names Spring's client span, which zico does not know. So where the Agent finds a header of its
own trace on the carrier, its client Span takes **that span ID** in zico (not run). The called service's Span then hangs under it.
In `both` the exporter keeps the span's real ID. If the place of injection comes too late for this, zico shows the called
service as a second root of the same trace (`SpanTrees`, read).

### Point 14: without Micrometer Tracing

- **Choice.** The Adapter registers its service `spans` (§ 10) when the context has a `Tracer` bean other than `Tracer.NOOP` and
  a `Propagator` bean whose `fields()` is not empty. The registration carries the state: `ACTIVE` in `zorka` and `both`,
  `IDS_ONLY` in `spring`. The bridge is **active** as long as a service is registered, with either state.

| Case | Active | Headers |
|---|---|---|
| Library absent | no; the Adapter's tracing classes are not loaded | Agent: `tracer.distributed`, `tracer.propagation` as in the Standalone Agent |
| `Tracer.NOOP` (no Micrometer bridge) | no | Agent |
| Switched off: 3.5 `management.tracing.enabled=false`, 4.x `management.tracing.export.enabled=false` | no: the `Tracer` is real, but the propagator has no fields (H, read) | Agent |
| Propagation configured empty | no, the same picture | Agent |
| Second context in the JVM | it registers too and waits; the oldest registration is used; one message | of the first |
| Context closed, DevTools restart | the registration ends with the context; the next one, waiting or new, takes over | Agent in between |
| Spans begun before the Adapter registers, or still open when it goes | such a Span never gets a span; its end is not reported | Agent |

- **"Agent" in the last column** needs a tracer that records. If nothing else receives traces, it stops at
  `ApplicationReadyEvent` (§ 8), and then nobody writes headers.
- **Reason.** One rule without property names covers both lines. Beans exist only after the Agent has started (F § For
  DESIGN-AGENT).
- **When the registration is removed** the Agent drops every link it holds, those of Async Spans included, so no
  class loader stays reachable.
- **Rejected.** Reading Boot's properties: they differ per line. Several active contexts: a Span does not know its context.

## 5. What is exported

### Point 7: minimum time

- **Choice.** `tracer.min.trace.time` holds for Micrometer Tracing as for zico: same setting, same rule
  (`TraceGroupRules.ownSubmit`). The rule also covers minimum times of a Probe Group (`http.trace.time`), the minimum number of
  calls, failed Spans that are always kept, and `DROP_TRACE`.

A nested Span ends before the time of its request is known: a query of 3 ms is wanted when the request took 1.5 s. So the
decision falls for the **local trace**, all Spans in this JVM under one outermost Span, on whatever thread:

| When | What the Adapter does |
|---|---|
| A Span ends that the rule keeps | exports it at once; the local trace is now kept |
| A Span ends that the rule does not keep, outermost still open | **holds** the span, with name, attributes and end time |
| The outermost ends, one Span was kept | ends the held spans with their own end times |
| The outermost ends, none was kept | abandons all of them |
| A Span ends after the outermost (Async Span) | exports it if the local trace was kept or the rule keeps the Span itself |

- **With 0 ms nothing is held** and nothing dropped, except by `DROP_TRACE`. 0 is the default of the Embedded Agent
  (Agent design, § 4).
- **Brave / OTel.** `abandon()` without `end()` leaves nothing in the export on both: Brave forgets the span, OTel never exports
  one that did not end (H, G 6; G 11: 2000 abandoned and a garbage collection, nothing reported). Both take an end time in the
  past (G 5).
- **Same as zico**, with one difference. A failed query in a short request is kept: zico gets the query alone, the exporter
  the whole request (G 7), so that no span lacks its parent. zico itself does this for Spans on several threads
  (`TraceGroup`).
- **Spans that are not Zorka's cannot be decided.** Micrometer ends own spans, and in `both` Spring's, before the request
  ends. They are exported whatever the time is. When the request is too short, **their parent is missing** in the backend:
  own spans in both modes (G 6), and Spring's server span in `both` if the request had no trace header (G 8). The user
  accepts this; the guide says it and names Spring's sampling as the way to less volume (§ 14).
- **Reason.** One value to understand, and the tracer's rules stay as they are; only their result is handed over.
- **Rejected.**
  - Export every Span (first draft): two rules for one setting.
  - `SpanExportingPredicate`: on Brave asked at each span's end, before the request's time is known.
  - Keeping every request that has an own span: then the setting does nothing for applications with `@Observed`, and in `both`
    nothing at all for web requests.
  - Holding own spans too, in a span processor per Micrometer bridge: leaves the common API and delays the application's own
    data.

### Point 8: sampling

- **Choice.** Spring's sampler decides at the start of the first span. Zorka never reads the decision, and zico gets every kept
  Span. A span is exported when it is sampled **and** kept.
- **Reason.** F scenario 8: probability 0 exports nothing, zico has the full trace with the trace ID that the headers carry.
  G 9: the same with held spans.
- **Consequence.** Slow requests are sampled no more often than others: with Boot's default of 0.1, one in ten arrives. For
  "all slow requests, no fast ones" set the probability to 1.0 and a minimum time.
- **Cost.** The calls stay for unsampled requests, on spans that do nothing (`isNoop()`, H).
- **Rejected.** Skipping the bridge when unsampled: zico would lose the common trace ID, and outgoing calls their headers.

### Point 15: `tracer.output.zipkin`

- **Choice.** Off while the bridge is active, in all three modes, with one warning. At the start it still counts as an output,
  at `ApplicationReadyEvent` no longer (§ 8).
- **Reason.** Both ways may lead to the same backend, with the same trace and span ids; the Agent cannot know.
- **Rejected.** Leaving it to the user: the double spans are hard to explain.

## 6. Spring's built-in spans

### Point 5: rule and list

Used by mode `zorka` to know what to suppress.

- **Choice.** An observation is built-in when (1) the class of its context is in a package of the list, or (2) its class is
  exactly `Observation.Context` and its name starts with `spring.security.` or `spring.batch.`, or is `rabbitmq.receive`.
  Everything else is the application's: an unknown observation is reported, never lost.
- **Reason.** F compared class, name and convention: only this combination is right for every entry, also with renamed
  observations and customized conventions. The name of a plain context is known when handlers are asked.
- **Only switched on by Spring** (JMS, drivers) and the **HTTP client binders** are built-in too: they measure work a Probe
  covers.
- **Exceptions.** `io.micrometer.observation.aop.ObservedAspect$ObservedAspectContext`, `reactor.netty.` (handlers the
  application registers itself), and Reactor's `Micrometer.observation` (plain, named by the application) are own.
- **Rejected.** Names only: set too late, and changeable by property. Convention classes: a customized one is the
  application's.

Context packages are matched as prefixes: `org.springframework.` covers Spring projects outside Boot too (Cloud Gateway,
Cloud Task, Spring AI). An application inside `org.springframework.` (Spring's samples) is misjudged. ● switched on by Boot,
○ with a property or bean, – not there. **Group** is the Probe Group whose Spans replace the entry (point 6), – none:

| Area, artifact | Context | Group | 3.5 | 4.0 | 4.1 | 4.2 |
|---|---|---|---|---|---|---|
| `spring-web` servlet, reactive | `o.s.http.server.[reactive.]observation.ServerRequestObservationContext` | `http.server` | ● | ● | ● | ● |
| `spring-web`, `spring-webflux` | `ClientRequestObservationContext` (two classes) | `http.client` | ● | ● | ● | ● |
| `spring-context` | `o.s.scheduling.support.ScheduledTaskObservationContext` | `jobs` | ● | ● | ● | ● |
| `spring-security-core` | `AuthenticationObservationContext`, `AuthorizationObservationContext` | – | ● | ● | ● | ● |
| `spring-security-web` | `…$FilterChainObservationContext`, `…$WebFilterChainObservationContext`; plain `spring.security.http.(un)secured.requests` | – | ● | ● | ● | ● |
| `spring-batch-core` | 3.5 `BatchJobContext`, `BatchStepContext`; 4.x plain `spring.batch.job`, `.step`, `.item.read`, `.item.process`, `.chunk.write` | `jobs` | ● | ● | ● | ● |
| `spring-graphql` | `ExecutionRequest-`, `DataFetcher-`, `DataLoaderObservationContext` | `graphql` | ● | ● | ● | ● |
| `spring-kafka` | `KafkaRecordSenderContext`, `KafkaRecordReceiverContext` | `kafka` | ○ | ○ | ○ | ○ |
| `spring-rabbit`, `-stream` | `RabbitMessage(Sender\|Receiver)Context`, `RabbitStreamMessage…` | `rabbit` | ○ | ○ | ○ | ○ |
| `spring-pulsar` | `PulsarMessageSenderContext`, `PulsarMessageReceiverContext` | `pulsar` | ○ | ○ | ○ | ○ |
| `spring-integration-core` | `MessageSenderContext`, `MessageReceiverContext`, `MessageRequestReplyReceiverContext` | `integration` | ○ | ○ | ○ | ○ |
| `micrometer-jakarta9` | `JmsPublishObservationContext`, `JmsProcessObservationContext` | `jms` | ● | ● | ● | ● |
| `micrometer-jakarta9` | `MailSendObservationContext` | `mail` | – | ○ | ○ | ○ |
| `r2dbc-proxy` | `io.r2dbc.proxy.observation.QueryContext` | `r2dbc` | ● | ● | ● | ● |
| `jersey-micrometer`, `micrometer-core` | `JerseyContext` (two classes) | `http.server` | ● | ● | ● | ● |
| `spring-data-redis` | `…lettuce.observability.LettuceObservationContext` | `redis` | ○ | – | – | – |
| `lettuce-core` | `io.lettuce.core.tracing.LettuceObservationContext` | `redis` | ○ | ● | ● | ● |
| `neo4j-java-driver-observation-micrometer` | `org.neo4j.driver.observation.micrometer.*` (about 25; 4.2: 38) | `neo4j` | – | ● | ● | ● |
| `micrometer-core` gRPC | `GrpcClientObservationContext`, `GrpcServerObservationContext` | `grpc` | ○ | ○ | ● | ● |
| `micrometer-core` binders | `httpcomponents.[hc5.]ApacheHttpClientContext`, `okhttp3.OkHttpContext`, `jetty.JettyClientContext` | `http.client` | ○ | ○ | ○ | ○ |
| `micrometer-java11`, `-jetty12` | `HttpClientContext`, `JettyClientContext` | `http.client` | ○ | ○ | ○ | ○ |
| `spring-data-mongodb` | `MongoHandlerContext` | `mongodb` | ○ | ○ | ○ | ○ |
| `mongodb-driver-core` | `com.mongodb.observability.micrometer.MongodbObservationContext` | `mongodb` | – | – | ○ | ○ |
| `spring-data-cassandra` | `CassandraObservationContext` | `cassandra` | ○ | ○ | ○ | ○ |
| `spring-data-elasticsearch` | `ElasticsearchObservationContext` | `elasticsearch` | – | – | ○ | ○ |
| `spring-ldap-core` | `ObservationContextSource$DirContextOperationObservationContext` | `ldap` | ○ | ○ | ○ | ○ |
| `spring-ws-core` | `SoapClientObservationContext`, `SoapServerObservationContext` | `soap` | – | – | – | ○ |
| `amqp-client`, `stream-client` | `com.rabbitmq.[client\|stream].observation.micrometer.*Context`; plain `rabbitmq.receive` | `rabbit` | ○ | ○ | ○ | ○ |
| RabbitMQ AMQP 1.0 client | `com.rabbitmq.client.amqp.observation.micrometer.*Context` | `rabbit` | – | – | – | ○ |
| `reactor-kafka` | `reactor.kafka.(receiver\|sender).observation.KafkaRecord…Context` | `kafka` | ○ | – | – | – |
| `rsocket-micrometer` | `io.rsocket.micrometer.observation.RSocketContext` | `rsocket` | ○ | ○ | ○ | ○ |


Source: a scan of all jars that `spring-boot-dependencies` 3.5.16, 4.0.11, 4.1.4 and 4.2.1 manage, for subclasses of
`Observation.Context` (455–548 jars a line), and Boot's auto-configurations. Prefixes of clause 1: `org.springframework.`,
`io.micrometer.jakarta9.instrument.`, `io.micrometer.core.instrument.binder.`, `io.micrometer.java11.instrument.binder.`,
`io.micrometer.jetty12.`, `org.glassfish.jersey.micrometer.`, `io.lettuce.core.tracing.`, `io.r2dbc.proxy.observation.`,
`com.mongodb.observability.`, `org.neo4j.driver.observation.`, `com.rabbitmq.`, `reactor.kafka.`,
`io.rsocket.micrometer.observation.`.

**Upkeep check**, beside the Probe Coverage Check (`src/zorka-e2e/coverage`). For each Boot line it collects from the managed
jars every subclass of `Observation.Context` **and** every constant name given to a factory method of `Observation` together
with a plain context (a class scan alone misses Security and Batch 6). It compares them with a golden list that has a verdict
per entry: built-in with its Probe Group or none, or own. It fails for an entry the list does not have, an entry no line has any
more, and an entry whose verdict differs from the rule. The metrics design uses the same rule.

## 7. Propagation, threads, errors

### Point 9: propagation

- **Choice.** Who handles headers is decided at run time, per call:

| State | Outgoing | Inbound |
|---|---|---|
| Active, `zorka` | Agent's place of injection → bridge → `Propagator.inject` through the carrier's setter | `begin` → `Propagator.extract` through the carrier's getter |
| Active, `both` | Spring's sender handler where Spring observes the call, else as in `zorka` | both sides, each for its own span |
| Active, `spring` | only Spring | Spring; the Agent only takes ids |
| Not active, `tracer.distributed=yes` / `no` | as today / nothing | as today / nothing |

- **Change.** Modules choose processors at start through `TracerModule.dtraceEnabled()`, before a bridge can be active. In
  the Embedded Agent it returns true with the tracer on, and `InjectContextProcessor`, `DTraceInputProcessor`,
  `DTraceOutputProcessor` and the Async Span calls look at the state first. The Modules stay as they are. When the bridge is
  active, `TraceContextHeaders.format` never runs.
- **Headers already there** are kept. If the trace ID is the Span's own, no `zorka.links` entry is made; other links are
  exported as that attribute. If Zorka's place of injection comes first and Spring's afterwards (`both`, for example Rabbit),
  Spring's setter replaces the header with its own; both name a span of this trace.
- **Baggage** is Micrometer's. On OTel `inject` writes it only while the span is in scope; Brave always does (H). So the
  Adapter opens a scope around `inject`.
- **Rejected.** Zorka's formatter with Spring's ids: writes other headers than the configured propagation, and no baggage.

### Point 10: threads

- **Choice.** The current span is captured at a hand-off and made current where the work resumes. A scope belongs to the
  frame that opened it and is closed by it on the same thread, also when the frame ends with an exception.
- **Reason.** F 4: `@Async` with and without propagation, servlet async, WebFlux and 100 parallel requests, no span with
  foreign ids.
- **Limits.** With `spring.reactor.context-propagation=limited` (Boot's default) an observation that lives only in the
  Reactor context is not seen: a query under it hangs one level too high, trace ID right (F limit 1). The guide recommends
  `auto`. A plain executor without propagation starts a new trace on both sides. Virtual threads need nothing special, as all
  state is in thread locals and frames; not run.
- **Rejected.** Following every scope of Micrometer: runs on each scope and gives nothing more. A scope handed to another
  thread: leaks.

### Point 11: errors

- **Choice.** The span gets `Span.error` when its Span is failed. An expected exception (`@Failure(ignore)`,
  `traceErrorExpected`) sets nothing.
- **No text that zico hides.** If `tracer.exception.message.exclude` hides the message of the exception or of one of its
  causes, or the error has no `Throwable` (a status, an error code), the Adapter passes an exception of its own without stack
  trace, whose message is the `error.type` value.
- **Brave / OTel.** Brave writes the message into the tag `error`. OTel sets status `ERROR` with the message as description
  and adds an event with type, message and stack trace, causes included (H). OTel gets its status only through
  `error(Throwable)`; an attribute `error.type` alone leaves it unset or, on 3.5, OK (H).
- **Failures of the Adapter.** Every call in both directions is caught, logged once per kind and counted in
  `AgentDiagnostics`. The Span then goes on without a span.
- **Rejected.** `span.tag("error", …)`: no status on OTel.

## 8. Trace-points-only tracer

### Point 12

- **Definition.** A **trace point** is a method with a Probe that begins, detaches or resumes a Span, hands work off, or
  writes attributes of a Span.
- **Choice.** The matcher `**` and the tuner are not set up; `traceSpyMethods` stays, so methods with a Probe are traced as
  today (`SpyMethodVisitor.emitProlog`). Probes that only count or measure say so with a new mark on `SpyDefinition` and are
  not traced.
- **Reason for the mark.** Processors are opaque to core, so it cannot tell. Without the mark a Probe is a trace point: a
  forgotten mark costs a little time and loses nothing. A Span begun in a marked Probe is reported as an error, and a test
  runs over all built-in definitions.
- **Stays.** Methods of annotations and of `resume` are trace points. `tracer.include` still adds methods, `tracer.exclude`
  still removes others.
- **When.** Decided once, at start, when no bean exists yet:

| Configured | Tracer |
|---|---|
| zico, Embedded zico, Zabbix, trace files, `tracer.output.zipkin` or `zorka.tracer.tuner.dir` | full |
| none of these; Micrometer Tracing on the class path and mode `zorka` or `both` | trace points only |
| otherwise, or `zorka.tracer=false` | off |

  The Standalone Agent never uses the second case.
- **A tracer without an output stops recording at `ApplicationReadyEvent`.** The table goes by what is expected; whether
  Micrometer Tracing really becomes active shows only when the beans exist. At that event the Adapter tells the Agent which
  services it has registered. If no output of traces is left, the tracer stops for the rest of the JVM, with one message: no Span
  begins any more, and traces open at that moment are dropped. It does not go on building Spans only to drop them.
  - An output is `spans` with the state `ACTIVE`, and every other output that is on. `spans` with `IDS_ONLY` is none, nor is a
    Zipkin output that point 15 switches off.
  - This holds for the full tracer as for trace points only. Woven classes stay as they are; an Adapter that registers later gets
    no Spans.
  - Until the event Spans are recorded as usual. If it never comes, nothing is stopped.
  - The mechanism, a stop flag in the tracer, is in the Agent design (§ 5, "Expected outputs").
- **Limits.** `tracer.max.trace.records` bounds only the held spans (§ 9); the minimum method time has nothing to do. The
  minimum number of calls (`tracer.min.trace.calls`) counts traced methods, so it practically never applies here. Method Calls
  between trace points are absent from Spans.
- **Rejected.** Excluding packages: never complete. Switching between the two at run time: retransforms all classes. Building
  Spans without an output and dropping them: the full cost for nothing.

## 9. Cost

### Point 16

- **Choice.** One live span per Span, all work on the thread that does the work already, every store bounded.
- **Reason.** Point 4 needs live spans; without a queue of its own the Adapter cannot fall behind.
- **Rejected.** Holding spans without a bound. The bound of `TraceGroup` (256): a slow request with 300 queries, the one people
  look for, would lose some. A thread of its own for ending spans: Micrometer's exporters have theirs.

Nothing was measured; `PERF-ZTX` and `PERF` do, with simulated work, against the budget of 5 %.

| Work | Thread | How often | Bound | At the bound |
|---|---|---|---|---|
| Check whether a bridge is active | caller | every begin, end, hand-off, resume, injection | one volatile read | – |
| Span: begin, attributes, end | thread of begin; end of an Async Span on any | per Span | as many as Spans | – |
| `withSpan` and close | thread of the frame | per frame with a Span and per resumed task; WebFlux several per request | – | – |
| Copy of the attributes | thread of the end | per Span | 2048 characters a value | cut |
| Suppressor (`zorka`): rule, one `currentSpan()` | thread of the observation | per observation; verdict cached per context class | number of classes | – |
| Held spans, only above 0 ms | ended by the thread on which the outermost Span ends | per Span below the minimum | `tracer.max.trace.records` (4096) per local trace | not held: never exported, counted |
| Live spans of Async Spans | – | per Async Span | `tracer.async.max` (10000) | Span and span are not begun |
| Age of an Async Span | thread that sweeps the table | – | `tracer.async.timeout` (300 s) | span abandoned |

- **Expired Async Spans** never reach zico, and now not the exporter either. If the expired Span was the outermost one, its held
  spans go with it.
- **The place in the table** is taken before the span is made, so an overflow makes none.
- **Many held spans at once.** A slow request with thousands of queries hands them to the exporter in one go. OTel's batch
  processor drops what exceeds its queue (2048 by default, read); Boot 4.2 has a property for the size.
- In `both`, Spring's spans cost what they cost without Zorka. A dropped request costs the same as an exported one up to
  its end. Unsampled spans do no work, but the calls stay.

## 10. Needs from the bridge

The Agent design provides the mechanism: how both sides find each other, class loaders, versions. This is what crosses. Types
are the JDK's; the interface names only make it readable. A **link** is the Adapter's object for a Span; the Agent only stores
it.

```java
/** Implemented by the Adapter, called by the Agent. */
interface ToAdapter {
    Object[] begin(Object parentLink, Object captured, String kind, long startMicros, Function<String, String> header);
    Object enter(Object link, Object captured);
    void leave(Object scope);
    Object capture();
    void inject(Object link, BiConsumer<String, String> header);
    void end(Object link, long endMicros, String traceType, Map<String, Object> attributes, String errorType, Throwable error,
             boolean keep);
    void drop(Object link);
}

/** Implemented by the Agent, called by the Adapter. */
interface ToAgent {
    void ids(String traceId, String parentId);
    Set<String> spanGroups();
}
```

The Adapter's state is no call of its own. It is part of the **registration of the service `spans`**, which uses the one method
the Agent design has for all services (its § 3):

```java
/** Called by the Adapter. */
Runnable provide(String name, Object service);

// name     "spans"
// service  Map<String, Object>: each method of ToAdapter under its name, and "state" -> "ACTIVE" or "IDS_ONLY"
// result   removes the service; no service means OFF
```

| Call | Thread | Moment | May be null | Lifetime |
|---|---|---|---|---|
| `begin` → `{link, traceId, parentId, spanId}` | instrumented method | end of the Probe's entry chain, or first use of the context | `parentLink`, `captured`, `kind` (none), `header` (no carrier). Result: no span wanted. In `spring`: `link` and `spanId` are null, and all of it when no span is current | link: until `end` or `drop`; getter: only during the call |
| `enter` → scope | instrumented or resuming | frame begins, or work resumes with what was captured | one of both arguments; result: nothing to close | until `leave` |
| `leave` | the same as `enter` | frame returns, also with an exception | – | – |
| `capture` → object | the one that hands off | hand-off, begin of an Async Span | result: no current span | until resumed or expired |
| `inject` | instrumented | before the request or message is encoded; not when the carrier has a header | – | setter: only during the call |
| `end` | frame's thread; Async Span: any | Span ends, before outputs get it. `keep`: result of `ownSubmit` | `errorType` (no error), `error` (no `Throwable`, or hidden) | the Adapter keeps the span while it is held, nothing of the Agent |
| `drop` | any that uses the table | Async Span expired or abandoned by the tracer | – | – |
| `provide("spans", …)` → removal | the Adapter's: context start; removal at context close or failed start | when the condition of point 14 holds; state `ACTIVE` (`zorka`, `both`) or `IDS_ONLY` (`spring`). A state never changes: a new one is a new registration | – | until the removal has run |
| `ids` | the one that starts a receiver observation | only with `IDS_ONLY`; for the outermost Span of this thread, ignored when its ids were used | `parentId` | – |
| `spanGroups` | the Adapter's, context start | once, when the Adapter registers; result: Probe Groups that make Spans with this configuration | – | – |

Requirements on the mechanism:

- The thread's tracer is disabled during every call into the Adapter, also from `LTraceHandler.pop()` and
  `TraceGroupRules.asyncEnded`, which have no guard today. Without it the instrumented classes of Brave and OTel re-enter the
  tracer (F).
- `parentLink` crosses threads with the hand-off, so that the Adapter knows the outermost Span of the local trace.
- After `end`, `drop` or the removal of the service the Agent holds no reference to a link, scope, captured object or the Adapter.
- Registration may come at any time after the start, and again after a context closed. Without a registered service each place
  costs one volatile read.
- **A tracer without an output stops recording at `ApplicationReadyEvent`.** At that event the Adapter's registrations tell the
  Agent whether any output of traces is left; `spans` is one only with the state `ACTIVE`. If none is left, the tracer stops for
  the rest of the JVM, with one message, and builds no Span any more, instead of building Spans and dropping them. What counts as
  an output: § 8. The mechanism: Agent design, § 5, "Expected outputs".
- Rate: a few calls per Span, on request threads. No queue and no waiting. Held spans are guarded by one short monitor per
  local trace, as `TraceGroup` has today.

Against the first draft, `settle`, both `waiting`, `enterLate`, `onThread`, `attributes` and `excluded` are gone, `expired` became
`drop`, `begin` answers with the ids, and `keep` and `spanGroups` are new. The call `active(state)` of both drafts is now the
registration. The Agent design takes the operations from this section and does not repeat them.

## 11. Changes in the Agent

| Class | Change | Why it cannot be avoided |
|---|---|---|
| core `ltracer/LTraceHandler`, `LTracer` | `begin`, `enter`, `leave`, `end` at the frames | nothing is told today when a Span begins; children and headers need its span |
| core `ltracer/AsyncTable`, `AsyncSpan`, `HandOff` | keep link and captured span; report expired entries | Async Spans have no frame |
| core `ltracer/TraceGroupRules` | `end` for each ended Async Span, under the guard | the only place that sees it. **Its rules do not change** |
| core `DispatchingSubmitter` | end of the entry chain triggers `begin` | kind and carrier are set by later processors |
| core `plugins/InjectContextProcessor`, `DTraceInputProcessor`, `DTraceOutputProcessor`, `AsyncInjectProcessor`, `AsyncBeginFromProcessor`, `TraceContextHeaders` | run-time state; own trace is no link; span ID of an own header (§ 4) | processors are chosen before a bridge exists |
| core `SpyDefinition`, `SpyMethodVisitor` | mark for Probes that only count | processors are opaque |
| core `LTracer`, `TraceHandler`, `LTraceHandler` | stop flag, set at `ApplicationReadyEvent` (§ 8; Agent design, § 5) | a tracer without an output would build Spans and drop them |
| zorka-common `DTraceContext` | unused trace ID can be set later (mode `spring`); a 32-digit ID with leading zeros keeps its length | otherwise zico and exporter print different ids |
| zorka-api | the mark on `SpyDefinition` | Modules may use only the Extension API |
| zorka-instrument `TracerModule` | no `**`, no tuner in the trace-points-only case; `dtraceEnabled()` embedded; Zipkin output off while the bridge is active, with either state (point 15) | – |

No other Module changes. The Standalone Agent has no Adapter: no service is registered, one volatile read, the same bytecode
for the same configuration. The Agent itself still touches no `ObservationRegistry`, wraps nothing and overwrites no header; the suppressor and
`Propagator` calls are the Spring Adapter's.

## 12. Trace modes and metrics

| In the registries | `zorka` | `spring` | `both` |
|---|---|---|---|
| Spring's and own meters | all | all | all |
| Zorka's meters | on or off, by the metrics setting | the same | the same |
| Exemplars of `http.server.requests` name | Zorka's server span | Spring's | Spring's |

No trace mode changes a meter, with Zorka's metrics on or off, the only setting the metrics design has. The trace side
touches only tracing handlers; metrics are recorded by `MeterObservationHandler`, a separate group (F § For DESIGN-METRICS; G 1–9
recorded the same meters in every scenario). The metrics side in turn never removes an observation. With a minimum time an
exemplar can name a request that was not exported.

## 13. Worked examples

Ids are the last four digits. Left zico, right the exporter; the trace ID is the same in each pair. Trees and ids of `zorka` are
runs of F on Boot 4.2; there the server span was made when Spring's observation started, here at Zorka's own begin, which gives
the same tree (G 1, 2). Everything for `both`, `spring`, the minimum time and Kafka is **not run** in an application; `both` and
the minimum time follow G 3–8. Letters stand for ids; Z is Zorka's, S Spring's.

### Servlet request with an `@Observed` method, JDBC and `RestClient`

F ran the call and the queries as two requests (scenarios 3 and 5, Brave); shown one after the other.

```
zorka    zico, trace …f981                       exporter, trace …f981
         http GET /s3               f981         GET /s3 SERVER                  f981
         ├─ db select 3             5910         └─ Service#observed             2458   own
         ├─ db select 31            90fe            ├─ db SELECT CLIENT          5910
         └─ db select 32            6ba8            ├─ own.observation           f707   own
                                                    │  └─ db SELECT              90fe
                                                    └─ own-span                  6600   own, Tracer API
                                                       └─ db SELECT              6ba8
         zico, trace …2369                       exporter, trace …2369
         http GET /s5               2369         GET /s5 SERVER                  2369
         └─ http GET client         cd65         └─ GET CLIENT                   cd65   header …2369-…cd65

both     zico, trace T                           exporter, trace T, no inbound header
         http GET /s3               Z1           GET /s3 SERVER                  Z1
         ├─ db select 3             Z2           └─ http get /s3 SERVER          S1     Spring's
         ├─ db select 31            Z3              └─ Service#observed          own
         └─ db select 32            Z4                 ├─ db SELECT              Z2
                                                       ├─ own.observation        own
                                                       │  └─ db SELECT           Z3
                                                       └─ own-span               own
                                                          └─ db SELECT           Z4
         http GET /s5               Z1           GET /s5 SERVER                  Z1
         └─ http GET client         S2           └─ http get /s5 SERVER          S1
                                                    └─ http get CLIENT           S2     header T-S2
                                                       └─ GET CLIENT             Z2
         with an inbound header                  caller's span
                                                 ├─ GET /s5 SERVER               Z1
                                                 └─ http get /s5 SERVER          S1 → S2 → Z2

spring   zico, trace T                           exporter, trace T, as without Zorka
         http GET /s3               Z1           http get /s3 SERVER             S1
         └─ db select 3, 31, 32     own ids      └─ Service#observed → own.observation, own-span
         http GET /s5               Z1           http get /s5 SERVER             S1
         └─ http GET client         S2           └─ http get CLIENT              S2     header T-S2
```

The same requests in mode `zorka` with `tracer.min.trace.time=1000`:

```
/s3 takes 1500 ms      zico and exporter as above: the queries of a few ms are held until the request ends
/s3 takes 20 ms        zico: nothing           exporter: Service#observed → own.observation, own-span; their parent is missing
/s5 takes 20 ms        zico: nothing           exporter: nothing
/s3, 20 ms, query 3    zico: db select 3       exporter: as above, whole request
   fails
```

### WebFlux request with R2DBC and `WebClient`

Scenarios 3 and 5, OTel, `spring.reactor.context-propagation=auto`. `Service#observed` ends with the assembly of the `Mono`;
that is Micrometer's behaviour.

```
zorka    zico, trace …6518                       exporter, trace …6518
         http GET /s3               138e         GET /s3 SERVER                  138e
         └─ async                   264c         ├─ Service#observed             bd80
            ├─ db select 3          225d         │  ├─ db SELECT                 225d
            ├─ db select 31         537e         │  └─ own-span                  8a11
            └─ db select 32         5b2e         │     └─ db SELECT              5b2e
                                                 └─ own.observation              8b93
                                                    └─ db SELECT                 537e
         zico, trace …c85a                       exporter, trace …c85a
         http GET /s5               e050         GET /s5 SERVER                  e050
         ├─ async                   18d8         └─ GET CLIENT                   8789
         │  └─ http GET client      8789
         └─ async                   a59b

limited  zico as above                           GET /s3 SERVER
                                                 ├─ Service#observed → …                as with auto
                                                 ├─ own.observation
                                                 └─ db SELECT (select 31)               one level too high

both     zico, trace T                           exporter, trace T, no inbound header
         http GET /s3               Z1           GET /s3 SERVER                  Z1
         └─ async → db ×3           Z2–Z4        └─ http get /s3 SERVER          S1
                                                    ├─ Service#observed → db, own-span → db
                                                    └─ own.observation → db
         http GET /s5 → async → client S2        GET /s5 Z1 → http get /s5 S1 → http get CLIENT S2 → GET CLIENT Z2

spring   zico, trace T                           exporter, trace T, as without Zorka
         http GET /s3               Z1           http get /s3 SERVER             S1
         └─ async → db ×3           own ids      ├─ Service#observed → own-span
                                                 └─ own.observation
         http GET /s5 → async → client S2        http get /s5 SERVER S1 → http get CLIENT S2
```

### Kafka: `POST /order` sends, another service receives

Both services run in the same mode. The header names the last send span that wrote it.

```
zorka, observation-enabled on and off
         zico                                    exporter
         http POST /order           H            POST /order SERVER              H
         └─ messaging send orders   P            └─ send orders PRODUCER         P      header by Propagator.inject
            └─ messaging process    R               └─ process orders CONSUMER   R
               └─ db                D                  └─ db INSERT              D

both, on
         http POST /order           H            POST /order SERVER              H
         └─ messaging send orders   S2           └─ http post /order SERVER      S1
            └─ messaging process    R               └─ orders send PRODUCER      S2     header T-S2
               └─ db                D                  ├─ send orders PRODUCER   Z2
                                                       ├─ process orders CONSUMER R
                                                       └─ orders receive CONSUMER S3
                                                          └─ db INSERT           D
both, off: as zorka, with http post /order SERVER (S1) between H and P

spring, on
         http POST H → send S2 → process R → db  http post /order S1 → orders send S2 → orders receive S3
spring, off: two traces on both sides, as without Zorka
         http POST H → send (own id)             http post /order SERVER         S1
         process orders, own trace → db          nothing: Spring makes no span, no header is written
```

In the last case zico has a trace that the exporter does not have; there is no pair to compare.

## 14. Criteria, parts, limits

### From criterion to test

Tests run in the suite `embedded` of `zorka-e2e` on all four lines unless noted: Zipkin with Brave, Jaeger and an OTel
Collector with OTel, an external zico beside them. "Unit" is the Adapter with both Micrometer bridges and an in-memory
exporter in `src/zorka`.

| Criterion | Mechanism | Test |
|---|---|---|
| `zorka` (default): no built-in span; OpenTelemetry names | §§ 2, 3, 6 | no exported span of a context on the list; tree by name |
| … a Probe Group that makes no Spans | § 3 | `kafka.instrument=no`: Spring's span and header are there |
| `both`: Spring's spans as in the baseline (names, kinds, attributes, also with a customized convention and `conventions=open-telemetry` on 4.2); Zorka's beside them | § 2 | Spring's part of the tree compared with a run without the Agent |
| `spring` equals the baseline, zico full | § 4 | both trees |
| `@Observed`, `@NewSpan`, `Tracer` spans once, right parent, every mode | § 2 | tree per mode; also with Spring's server observation off |
| One trace ID, with and without inbound header, every mode; 64 bits | point 1, § 4 | ids from zico and the backend |
| Two services over HTTP and Kafka; only the configured headers, each once | point 9, § 4 | recorded headers; parent in zico; Kafka with observation on and off |
| Sampling 0 | point 8 | backend empty, zico full |
| Minimum time: short, slow, failed query, late Async Span, limit reached | point 7 | the same requests in backend and zico; unit for order and bound |
| Errors, expected errors, hidden messages | point 11 | status per backend; no hidden text in the export |
| `@Async`, servlet async, Reactor, virtual threads; no leak | point 10 | trees; `currentSpan()` is null on every pool thread afterwards |
| No trace mode changes a Spring metric | § 12 | meters and tags equal in three modes |
| Only trace points instrumented; full tracer with zico | § 8 | list of traced methods against the definitions |
| No Micrometer Tracing, disabled, `Tracer.NOOP` | point 14 | start, request, no error in the log, Agent's headers with zico as output |
| Tracer without an output stops | §§ 8, 10 | `Tracer.NOOP` and no zico: one message, no Span begins after `ApplicationReadyEvent`; with zico it goes on |
| Second context, restart, no class loader kept | point 14, § 10 | unit, with a weak reference to the class loader; also with held spans |
| Built-in list complete | § 6 | upkeep check; fails with one entry removed |
| No Span twice with `tracer.output.zipkin` | point 15 | Zipkin has each span ID once; one warning |
| Standalone Agent unchanged | § 11 | Quickcheck, suites `spring` and `annotations` |

### Parts of `TRACING`

| # | Part | Needs |
|---|---|---|
| 1 | Trace-points-only tracer with the mark in the Extension API | – |
| 2 | Agent side: calls at begin, frames, hand-off and end; guard; run-time propagation | – |
| 3 | Built-in rule, golden list with Probe Groups, and its check | – |
| 4 | Adapter's live spans: names, kinds, attributes, errors, threads, minimum time. This is mode `both` | 2 |
| 5 | Mode `zorka`: suppressor | 3, 4 |
| 6 | Mode `spring` and ids for zico, life cycle, `tracer.output.zipkin` | 4 |
| 7 | e2e with the backends, two services | 1, 5, 6 |

The first draft had nine: enrichment and the matching rows per technology are gone.

### Limits for the guide

- `zorka`: dashboards made for Spring's span names do not work, and customized conventions have no effect on traces. Spans of Spring
  Security and of Batch items are not there.
- `both`: HTTP requests and calls, messages with `observation-enabled`, scheduled tasks and other work both sides know are there twice. With
  an inbound trace header the two server spans stand side by side.
- `tracer.min.trace.time` above 0: own spans of a short request arrive without their parent; in `both` Spring's server span too, if the
  request had no trace header. A called service exports by its own time, so its parent can be missing. Log lines and exemplars can
  name a trace that was not exported. To cut volume without this, use Spring's sampling.
- Sampling (default 0.1) and minimum time both apply. All slow requests: probability 1.0 and a minimum time.
- `zorka`: an outgoing call that Zorka's Probe misses although its Probe Group is on carries no trace header.
- WebFlux: set `spring.reactor.context-propagation=auto`, else some queries hang one level too high.
- An own span made in a request that `http.trace.exclude` names starts its own trace in `zorka`.
- Upstream services with 64-bit trace ids: OTel applications show them with leading zeros.
- `spring`: with Spring's messaging observations off, zico has traces that the exporter does not know.
- An empty `management.tracing.propagation` counts as tracing switched off.
- Not run yet: `both`, `spring` and the minimum time in an application; Jetty, Undertow, virtual threads, messaging, gRPC and stores
  other than JDBC and R2DBC H2.
