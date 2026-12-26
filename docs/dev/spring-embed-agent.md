# Embedded Zorka agent: structure, bridge, configuration, start and packaging

Status: **accepted 2026-12-25, with the changes of Round 2**. Nothing is implemented yet. The decisions are in [Choices the user
accepted](#choices-the-user-accepted), the history in the two sections after it.

Covers how the Agent is split, how it is configured from Spring's properties, how it starts late inside a Spring Boot application,
how the two sides talk to each other, and how all this is packaged. What crosses the bridge is described in
`spring-embed-metrics.md`, `spring-embed-tracing.md` and `spring-embed-zico.md`.

"Run" marks what an experiment showed on real applications (Boot 3.5.16 and 4.2.1 unless named otherwise, JDK 17 to 25); "read" is
taken from sources. What was neither run nor obvious is called "not proven", with the test that has to prove it.

## 1. Overview

```
 JVM start                                   application's class loader(s)
 ---------                                   ----------------------------
 Launcher  (system loader)                   Starter: listener on ApplicationEnvironmentPreparedEvent
   keeps the Instrumentation handle   <----    reads zorka.* from Spring's Environment, calls the Launcher
   |                                            |
   | extracts, appends to the bootstrap search  |
   v                                            v
 Runtime  (bootstrap loader)                 Spring Adapter (beans)
   EmbeddedAgent -> AgentInstance              metrics -> MeterRegistry
   Probes, tracer, metric store                Spans   -> Micrometer Tracing
          ^                                    traces  -> Embedded zico
          |                                         ^
          +------------- Bridge --------------------+
              named services, JDK types only
```

| Term | Meaning |
|---|---|
| Launcher | A few JDK-only classes that the JVM calls before `main()`. They keep the `Instrumentation` handle and do nothing else until the Starter calls |
| Runtime | The embedded build of the Agent: one jar, carried as an opaque entry, never on the application's class path |
| Starter | The dependency of the application: the listener that starts the Agent, and the Spring Adapter |
| Bridge | The meeting point of Runtime and Spring Adapter. It is not the Spring Adapter: the Adapter is one of its two users |

The order of events is always: JVM calls the Launcher; Spring resolves its configuration; the Starter hands the `zorka.*`
properties to the Launcher; the Launcher starts the Runtime; the context is created, and its beans register at the Bridge.

## 2. Structure

### Modules

**Choice.**

| Part | Module | Artifact |
|---|---|---|
| common | `shared/zorka-common`, `shared/zorka-slf4j`, `agent/zorka-api`, `agent/zorka-core`, `agent/zorka-instrument` | as today |
| standalone | `agent/zorka-agent` | the same `zorka.jar`: home directory, `zorka.agent.jar`, manifest |
| embedded | new `agent/zorka-embedded`, package `com.jitlogic.zorka.embedded` | the Runtime: a shaded jar like `zorka-agent`'s, without `Premain-Class` |

What `AgentMain` does besides finding its home directory moves into an installer in `zorka-core`. Both entries build a
configuration and call it. The shade settings (relocation of ASM and slf4j, artifact list) are in `agent/pom.xml`, so that both
jars are shaded alike. What else the two parts would have in common is in [One copy of everything](#one-copy-of-everything).

**Reason.** The Standalone jar keeps its content apart from the moved classes, and nothing of the embedded part can change its
behavior. The seams that the hot path needs (§ 3) are in `zorka-core`, but their JDK-typed side is only in the Runtime.

**Rejected.**
- One jar with two entries: simpler to build, but the Standalone jar would change, and an attached Standalone Agent would bring
  embedded classes of another version onto the bootstrap path.
- Splitting `zorka-core` or `zorka-instrument`: nothing in them is only for one side except the seams named below.

**Changes in** `agent/pom.xml`, `agent/zorka-agent/pom.xml`, and the classes of the next table.

### Classes

Every class `AgentMain` uses directly, and every new one:

| Class | Today | Part | Module |
|---|---|---|---|
| `AgentMain` | `zorka-agent` | standalone | `zorka-agent`; keeps the home check, `zorka.agent.jar` and its prints, then calls `AgentInstaller` |
| `JdkModuleOpener` | `zorka-agent` | common | `zorka-core`; prints to a sink that the entry passes in |
| `ZorkaUtil` | `zorka-common` | common | unchanged |
| `AgentConfig` | `zorka-core` | common | `zorka-core`; can be built without a home directory; builds its properties from layers that the entry passes in |
| `AgentInstance` | `zorka-core` | common | `zorka-core` |
| `ZorkaControl` | `zorka-core` | common | `zorka-core`; registered by `AgentMain` only, see below |
| `MainSubmitter` | `zorka-core` | common | `zorka-core` |
| `RealSpyRetransformer` | `zorka-core` | common | `zorka-core`; selecting and retransforming classes go to `ClassRetransformer` |
| `SpyClassLookup` | `zorka-core` | common | unchanged |
| `BuiltinModules` | `zorka-instrument` | common | unchanged |
| `SpyClassTransformer`, `DispatchingSubmitter`, `Tracer`, `MBeanServerRegistry` (through `AgentInstance`) | `zorka-core` | common | `zorka-core` |
| **`AgentInstaller`** | new | common | `zorka-core`: takes `Instrumentation`, `AgentConfig`, catalogs, the `SpyRetransformer`, the sink of `JdkModuleOpener` and an optional step after the Modules; returns the `AgentInstance` |
| **`ClassRetransformer`** | split from `RealSpyRetransformer` | common | `zorka-core`: which loaded classes can be changed, and retransforming a list of them in blocks; logs with the logger of its user |
| `ZicoOutput` | `ZicoHttpOutput` | common | `zorka-core`, renamed: queue, session, retries and their settings for both tracers; sends through a `TraceTransport` |
| `LTraceOutput` | `LTraceHttpOutput` | common | `zorka-core`, renamed: still the one output of the Local Tracer, with its encoder; works with either transport |
| `STraceHttpOutput` | `zorka-core` | common | stays, below `ZicoOutput`; its resend loop reads the answers of the transport |
| **`HttpTraceTransport`** | split from `ZicoHttpOutput` | common | `zorka-core`: the HTTP request, its answers and the log lines about them |
| **`AgentResources`** | new | common | `zorka-common`: opens the Agent's own resources, by default through the class; `setSource` sets another source |
| **`AgentThreadFactory`** | new | common | `zorka-common`, next to `AgentThread`: the one place that constructs an `AgentThread` (§ 3, Removal and leaks) |
| **`SpanConsumer`** (slot), **`MetricSubscriptions`**, **`TraceTransport`** | new | common | `zorka-core`: the seams of § 3 with Agent types |
| **`SpanControl`** | new | common | `zorka-core`, package `core.bridge` like `SpanConsumer`: the tracer's side of `span-control` and of the removal of `spans`; `NONE` until `TRACING` implements it |
| **`MetricRowSource`**, **`MetricRow`** | new | common | `zorka-core`: where `MetricSubscriptions` gets the rows from, one view per subscriber; positions and values in a row. `AgentInstance.getMetricStore` sets the source, `NONE` until `METRICS` fills it |
| **`ServiceFailures`** | new | common | `zorka-core`, package `core.bridge`: counts and logs the failures of one registration or service (§ 3, Failures) |
| **`EmbeddedAgent`** | new | embedded | `zorka-embedded`: entry point |
| **`Bridge`** | new | embedded | `zorka-embedded`: `provide` and `find`, and the constants of both sides; holds only the `ServiceRegistry` |
| **`ServiceRegistry`**, **`Acceptor`** | new | embedded | `zorka-embedded`, not public: the Agent's services and the registrations of the application's. One `Acceptor` for each kind of service of the application translates its JDK types to the seam |
| **`SpanService`** | new | embedded | `zorka-embedded`, not public: the `Acceptor` of `spans` and the operations of `span-control`, both for one `SpanControl` |
| **`EmbeddedConfig`**, **`KeyMapping`** | new | embedded | `zorka-embedded`: defaults and mapping of § 4; the defaults file `embedded.properties` lies next to them |
| **`LoadedClasses`** | new | embedded | `zorka-embedded`: the pass over loaded classes (§ 5): which are the application's own, their order, the clock. Retransforms through `ClassRetransformer` |
| **`DeferredRetransformer`** | new | embedded | `zorka-embedded`: the `SpyRetransformer` of the Embedded Agent; collects requests until the pass is done, then passes them and all later ones to `RealSpyRetransformer` (§ 5) |
| **`BridgeTraceTransport`** | new | embedded | `zorka-embedded`: the `TraceTransport` that calls the service `traces` |

`ZorkaControl` (the MBean that reloads the configuration) stays out of the Embedded Agent: its settings change only with a JVM
restart.

### One copy of everything

**Rule.** No class is copied between the parts, not even in a changed form. Code that both Agents need lives once, in a common
module. The standalone and the embedded part keep only what differs, and pass it to the common code as an argument, a setting or a
small interface. A class that does both is split.

**Reason.** Both Agents must behave alike wherever this document does not name a difference, and a correction must reach both.
`zorka-agent` and `zorka-embedded` therefore never depend on each other in main code, and neither has a class the other could want.

What both Agents do, and where the single copy lives:

| What | Single copy | Standalone part keeps | Embedded part keeps | Why there |
|---|---|---|---|---|
| Start sequence: class lookup, `AgentInstance`, loggers, check of `spy`, module opener, `MainSubmitter`, transformer, Modules | `AgentInstaller`, `zorka-core` | home check, `zorka.agent.jar`, `ZorkaControl` | guard, request, step after the Modules | needs only classes of `zorka-core`; one order for both (§ 5) |
| Opening JDK packages | `JdkModuleOpener`, `zorka-core` | sink: `System.out` | sink: the log at `DEBUG` | only the output differs |
| Loading and reading the configuration | `AgentConfig` and `ZorkaConfig`: one method, `ZorkaConfig.loadLayers`, puts layers of properties (`ConfigLayer`) over the bundled ones | the layer `<home>/zorka.properties`, `include` | the layers `embedded.properties` and mapped keys | typed reading, error counting and the bundled defaults are the same |
| Default values | the bundled `zorka.properties` and the constants of `AgentConfigProps` | – | `embedded.properties`: only values that differ (§ 4, Defaults) | a changed default reaches both |
| Names of the keys on the closed list | `AgentConfigProps`, where a constant exists | – | `KeyMapping` refers to the constants; other names are literals there, kept complete by the unit test | Modules cannot use `AgentConfigProps`, so some names exist only where they are read |
| Log outputs and check of log levels | `AgentConfig.initLoggers`, `ConsoleTrapper`, `FileTrapper`; `ZorkaLogLevel` knows the valid names | – | `KeyMapping` asks `ZorkaLogLevel` and has no list of its own | the embedded defaults select the output, no code does |
| Selecting loaded classes and retransforming them | `ClassRetransformer`, `zorka-core` | – | `LoadedClasses`: own classes (it asks only `canRetransform`) and the clock | `RealSpyRetransformer` and the pass use it with other block sizes, waits and log levels: one class, 100 ms and `ERROR` for today's requests; 250 classes, no wait and `DEBUG` for the pass |
| Replay of Module Triggers | `ModuleManager.replayTriggers` | – | – | `AgentInstance.reload()` and `LoadedClasses` call it |
| Sending traces: queue, session, retries and their settings, encoding | `ZicoOutput`, `LTraceOutput`, `zorka-core` | – | `BridgeTraceTransport` | see "Trace encoding" below |
| HTTP to zico | `HttpTraceTransport`, `zorka-core` | – | – | both Agents can send to an external zico; the Streaming Tracer's output uses it too |
| Agent threads | `AgentThreadFactory`, `zorka-common` | constructs directly | constructs on `ZORKA-starter` or `ZORKA-threads` | § 3, Removal and leaks |
| Build: shade settings, removal of an old jar, check of the entry count and of the instrumentation classes, Failsafe settings | `pluginManagement` of `agent/pom.xml`: executions without goals, so they run only in a module that names them and adds the goals | manifest | – | both jars are made and checked alike |
| Tests of the packaged jar: scan, content, slf4j isolation, forked JVM | test classes of `zorka-agent`, given to `zorka-embedded` as its test jar | premain smoke test | start with the test launcher | they take the jar from the property `agent.jar` |

The application's side has the same rule among its own artifacts and towards the Runtime:

| What | Single copy | Why there |
|---|---|---|
| Protocol number, names of services and operations, positions in rows, request keys, `zorka.adapter.` | `static final` constants of primitive type or `String` in `Bridge` and `EmbeddedAgent`. Launcher, Starter, Spring Adapter and Embedded zico compile against `zorka-embedded` with scope `provided` | the compiler copies such constants into the using class, so nothing links to the Runtime (§ 3, Meeting point), and each side keeps the number it was built with, which the version check needs. A unit test refuses any other reference to `com.jitlogic.zorka.embedded` |
| Format of messages printed without the Runtime | the Launcher; the Starter calls it | the Starter depends on the Launcher anyway |
| `runtime.properties` | read by one class of the Launcher, which the Starter uses; written only by the packaging library, also for `zorka-spring-agent` | two writers could disagree about size or digest |
| Work of the Maven and the Gradle plugin on the jar | packaging library (§ 6) | the plugins only translate the build model |

What still exists twice, on purpose:

- **The line format of `ConsoleTrapper`** in the Launcher: time, level, tag, text. The Launcher prints before the Runtime is
  there, and a class of the Runtime on the application's class path is not allowed. Relocating a class into the Launcher for one
  line of code is not worth it; a unit test of the Launcher compares its line with that of `ConsoleTrapper`.
- **`appendToBootstrapClassLoaderSearch`** in `AgentMain` and in the Launcher: one call of the JDK, made before any common class
  can be loaded, with different checks around it.
- **The services file of the relocated slf4j**, `META-INF/services/com.jitlogic.zorka.deps.slf4j.spi.SLF4JServiceProvider`: one line,
  in the Runtime (made by the shade plugin) and in the Launcher (§ 6, why it is needed there). A test of the Launcher's jar compares
  name and content with the Runtime's file, so a changed relocation or provider fails the build. Copying it out of the Runtime
  during the build was rejected: it needs the packaged Runtime, which is missing when only tests run.
- **Compiled classes, never sources**: the common classes in `zorka.jar` and in the Runtime, the Launcher in the application jar
  (§ 6), and the relocated `zorka-common` of Embedded zico (below).

**Check.** The content test of `zorka-embedded` compares the Runtime with `zorka.jar`: outside `com/jitlogic/zorka/agent/`,
`com/jitlogic/zorka/embedded/` and `META-INF/` both have the same entries with the same CRC. This shows that both jars carry the same common code
and that nothing else was added to one of them. A copy under another name is a matter for the Review.

**Rejected.** An additional common module for the shared start code: `zorka-core` is already in both jars and has all it needs. An
abstract base class for `AgentMain` and `EmbeddedAgent`: they share one call, not a life cycle. An output class of its own for
Embedded zico, or one beside today's hierarchy: it would repeat the queue, session, resend and lost-Span rules.

### Seams

- **Tracer outputs**: `Tracer.addOutput` stays. When the tracer is on is decided in § 5. `TraceOutputs` in `zorka-core` has the one
  copy of the conditions under which external zico, Zabbix and Zipkin are on; `TracerModule` creates its outputs by them.
- **Metric consumers**: the Module `metrics` runs when a native output **or** an expected subscriber exists; `InitModule` uses the
  same condition (`MetricsModule.wanted`). For a subscriber alone the Module only declares the JVM metrics: the collector's export,
  the `zorka_stats` scanner, the filters and the outputs stay tied to native outputs (`spring-embed-metrics.md` § 8). The subscriber
  is one of the expected outputs, a set that only the Embedded Agent fills (§ 5), so nothing changes for the Standalone Agent: there
  `metrics = yes` exports and scans also without a native output.
- **Trace encoding**: the seam is in the existing base class. `ZicoOutput` hands each block to a `TraceTransport` instead of
  calling the HTTP client; everything else stays where it is, so both tracers and both transports share one copy. "The in-memory
  output" below is an `LTraceOutput` with the `BridgeTraceTransport`; it uses the same encoder, so the bytes stay identical (run in
  the prototype).

  For each block the transport answers with **two values that do not depend on each other**: the result, and whether the block is
  surely not stored. An answer also says whether it was taken for the expired session (over HTTP: a 401, never a 412), so the
  output counts one such answer for a record.

  | Result | HTTP | Bridge | The output then |
  |---|---|---|---|
  | stored | a status below 300 | `true` | goes on with the next block |
  | session unknown | 401 while the record may still be resent for it, 412 | `false` | starts a new session and, while attempts are left, sends the record again |
  | failed | any other status, no connection, no answer | an exception | the same |
  | gone | never | the service is no longer registered: found before the call, or after a call that threw | ends the record without another attempt; the next record starts a new session |

  | Surely not stored | HTTP | Bridge |
  |---|---|---|
  | yes | nothing was sent, or the request was sent once and answered with 4xx (401 and 412 included) or 500, as today | the service was not called, or it answered `false` |
  | no | everything else, also a 401 after the HTTP client had sent the request again by itself | an exception, see below |

  - The output marks a Span as unsent only when no attempt to send its trace can have stored it, as `LTraceOutput.sendRecord`
    does today. Then the Span goes with the chunk of the Span around it.
  - With each block the output says whether a 401 may still count as an expired session: only the first of a record, and only when
    there are retries, as today. Any other 401 is "failed".
  - **An exception of `traces`** does not say that nothing was stored. `AgentSessions.submitTrc` promises "all its Spans are stored
    or none", but `MemoryStore` takes them one by one (`TraceStore.addAll`), and the zico design has no such promise yet. So the
    Span keeps its mark: in the worst case it is missing in the list and still shown in the Call Tree around it, but the chunk
    around it never stores it a second time. If `spring-embed-zico.md` promises all or nothing, this cell becomes "yes", as for a
    500 over HTTP.
  - **The transport reports its own failures**, not the resend loop: HTTP with today's lines (`Session expired. …` at `INFO`,
    `Error sending trace record: …` at `ERROR`, for each attempt), the Bridge as in § 3, Failures. "Gone" and `false` give no message
    there. The loop only logs what fails before a block reaches the transport, that is while encoding, as today.

  The transport also decides:

  | | HTTP | Bridge |
  |---|---|---|
  | can it take data now | always | while a consumer is active |
  | the queue refuses a record | `submit` returns false, as today | counted in `EmbeddedTracesDropped`, `submit` returns true (§ 3, "Two trace outputs at once") |
  | a record is given up, after the last attempt or as "gone" | not counted, as today | counted in `EmbeddedTracesDropped` |

  Queue length and retries stay settings of the output. For the Bridge `TracerModule` passes fixed ones: 256 records, one
  repeated attempt, no wait. It gets the transport from the embedded entry, together with the expected output `traces` (§ 5).

  **Rejected.** Another `HttpHandler` instead of a new interface: ids and session would be written into headers and parsed again,
  and it cannot say that it takes no data now.
- **Resources**: `ZorkaConfig` and `ZtxMatcherSet` opened files of the Agent's jar with `Class.getResourceAsStream`. For a class
  of the bootstrap loader this looks only on the system class path. They now call `AgentResources.open`, whose default does the
  same; the Embedded Agent sets a source (`setSource`) that reads from the `JarFile` the Launcher holds open. This is what keeps
  the Runtime off the application's class path (§ 6, run).

### Classes with the same name

**Choice.** No artifact on the application's class path contains a package of the Runtime. Whoever needs `zorka-common` there,
today only Embedded zico, relocates its own copy at build time. The packaging library fails the build when a library of the
application contains `com/jitlogic/zorka/common/`, `/core/`, `/api/`, `/instrument/` or `/embedded/`.

**Reason.** The bootstrap loader is always asked first, so the Agent's class wins over a class of the same name in the application
(run). The rule also holds next to a Standalone Agent of any version, which is on the bootstrap path as well.

**Rejected.** Requiring equal versions: a Standalone Agent of another version still wins. Relocating inside the Runtime: the same.

`zorka-annotations` (`com.jitlogic.zorka.annotations`) is no part of the Runtime and stays allowed. An application that compiles
its own Extension Module against `zorka-api` needs that jar with scope `provided`; the message of the failed build says so.

### Legacy parts removed

| Removed | Check that nothing else uses it |
|---|---|
| `AgentConfig.writeCfg`, `ZorkaConfig.writeCfg` | removed. There was no caller in `agent`, `shared`, `backend` (searched). Not part of `zorka-api` |
| `AgentConfig.persistent`, `setPersistent` | removed. It was read only by `writeCfg`. Three test helpers (`InstrumentFixture`, `ZorkaFixture`, `ExtensionTestKit`) had written it and dropped the line. The fixture `LinkUse` of the Policy Check test read it only as an example of a forbidden link; it now reads `SpyClassLookup.INSTANCE`, a static field that is not final, since a constant such as `DEFAULT_CONF_PATH` would be copied by the compiler and no link would remain |
| `AgentConfig.agentAttrs`, `getAgentAttrs`, `AgentConfigProps.ZORKA_AGENT_PROP` (the open map `zorka.agent.*`) | removed. The getter had no caller. The attributes on traces come from `agent.attrs.*` (`ModuleRegistry.buildAgentAttrs`) |

The third row was in the way: were the open map `zorka.agent.` still there, it would turn `zorka.agent.attrs.local.service` into the wrong key. The
compiler proves each removal, and the unchanged suites of `zorka-e2e` prove the behavior. Keys of the bundled `zorka.properties`
that no code reads (`zorka.log.size`, `.num`, `.trace`, `.fname`, `zorka.syslog*`, `syslog`, `spy.debug`) are not removed: that
file stays unchanged.

## 3. Bridge

### Meeting point

**Choice.** One public class of the Runtime, `com.jitlogic.zorka.embedded.Bridge`, with static state and JDK types only:

```java
public final class Bridge {
    /** Raised when an existing contract changes; compared by the Starter before it registers anything. */
    public static final int PROTOCOL = 1;

    /** Offers a service of the caller under a name. The Runnable, never null, removes it; further calls of it do nothing. */
    public static Runnable provide(String name, Object service);

    /** @return a service of the Agent, or null when this Runtime has none of that name */
    public static Object find(String name);
}
```

The Spring Adapter gets the class once, with `Class.forName(name, true, null)`, after the Launcher has reported a start. It calls
the two methods through method handles and never links to the class.

`EmbeddedAgent` makes the registry of the services before it calls the installer and hands it to `Bridge` only when the start has
succeeded, after the start line. Neither method ever throws. Without a running Agent, so also after a failed start, `find` returns
null and `provide` a `Runnable` that does nothing. The same `Runnable` comes back for a service that is refused (Failures) and for a
name that this Runtime does not take, with one line at `DEBUG`; nothing of the caller is kept then.

**Reason.**
- The class lives in the bootstrap loader, so there is exactly one, whichever loader the application uses: Boot's
  `LaunchedClassLoader`, the plain class path with `-javaagent`, or DevTools' restart loader.
- A class of the application that links to it before the Runtime is on the search path stays broken for the whole JVM (run). A
  name in a string cannot break anything.
- With names and JDK types a new payload needs no change of the mechanism.

**Rejected.** Objects in system properties: Spring reads all system properties, and an object there breaks the next context (run).
An interface in a jar that both sides see: it would have to be on the system class path, which `java -jar` of a Boot jar does not
offer to a library.

### Services

A service is a function object, or a `Map<String, Object>` of named function objects when it has several operations. Its rows are
`Object[]`.

| Name | Provided by | Type | Kind |
|---|---|---|---|
| `spans` | Spring Adapter | `Map<String, Object>` of operations | per Span |
| `span-control` | Agent | `Map<String, Object>` of operations | per Span, called back from the Adapter |
| `metrics` | Agent | `Function<Consumer<List<Object[]>>, Runnable>` | periodic |
| `traces` | Embedded zico | `Function<Object[], Boolean>` | bulk |
| `ready` | Agent | `Consumer<Set<String>>` | once per application, see § 5 |

Extending a contract without a new protocol number:

- a new operation: the Agent calls only operations that are there, the Adapter uses only those it finds;
- a new element at the **end** of a row: the receiver ignores what it does not know;
- a new service name.

Everything else raises `PROTOCOL`.

### Kinds of call

**Per Span**, on the application's threads. The operations of `spans` (Agent → Adapter) and `span-control` (Adapter → Agent),
with their arguments and their meaning, are those of `spring-embed-tracing.md` § 10, and only there. Each method of its two
interfaces is an entry of the service's map under the method's name. Its type:

- up to two arguments: the matching type of `java.util.function`;
- more: one `Object[]` with the arguments in the order of that section; numbers and booleans are boxed;
- several results: an `Object[]`.

Examples:

```java
"begin"   Function<Object[], Object[]>                       // spans: a row of arguments -> a row of results, or null
"inject"  BiConsumer<Object, BiConsumer<String, String>>     // spans: link, header setter
"ids"     BiConsumer<String, String>                         // span-control: trace id, parent id
```

- The call `active(state)` of the tracing design is no operation but the registration: the map given to `provide` has the
  `String` entry `state` with `ACTIVE` or `IDS_ONLY`, and removal means `OFF`. An Adapter whose tracing is not active does not
  register.
- At registration the Agent unpacks the map into an immutable `SpanConsumer` with one final field per operation and stores it in a
  `volatile` field of `zorka-core`. The tracer reads that field once per place; without a consumer the cost is this read and a
  null check.
- Handles are opaque: the Agent only stores the Adapter's link, scope and captured object.
- **The thread is quiet during the call**: `SpanConsumer` sets the tracer's `disabled` flag of the thread *and* the re-entry flag of
  `MainSubmitter`, and restores both to what they were. Both are needed: a tracer Probe (`traceReturn`, `LTraceHandler.pop`) sets
  neither, and a Spy Probe inside the call would otherwise switch the tracer on again when it returns. This holds for every caller,
  also for `TraceGroupRules.asyncEnded` and for `AsyncTable` when an entry expires; they pass no handler, and the thread's own is taken.

E1 measured the shape (two rows, boxed values, four operations, both `try` blocks, one begin and end):

| ns per Span | JDK 21 | JDK 25 |
|---|---|---|
| without a consumer | 0.2–1.3 | 0.2–1.1 |
| named operations with rows | 12.5 | 4.3 |
| the same through an abstract class, as in the prototype | 10.4 | 10.5 |
| consumer that throws an `Error` each time | 278 | 261 |

So rows and generic types cost about 2 ns at most, nothing compared with what the Adapter does. The re-entry flag was not in this
measurement; it adds one read of a `ThreadLocal`. A typed service without arrays was therefore rejected: it saves nothing and
every new value would change a signature.

**Periodic** (metrics), on the Agent's scheduler:

```java
Function<Consumer<List<Object[]>>, Runnable>     // service "metrics": subscribe(rows) -> end
```

- `subscribe` calls the consumer once with the current state, on the caller's thread and before it returns, also when there is no
  metric yet. Then it calls it on the thread of the scheduler after a collector cycle with changes: after `rollInterval`, before the
  export. No call is made while a lock of the metric store is held. Suppliers inside rows are read by any thread.
- One call at a time per subscriber, by a lock per subscriber: a cycle waits for a first call that is still running. The order of the
  locks is subscriber, then store.
- When the last metric is removed, the collector ends its cycles. With a subscriber it schedules one single run more, which only
  hands over the last removals: no observer, no roll, no export.
- The rows of a call that threw are not sent again.
- The row layout is that of `spring-embed-metrics.md` § 7.

**Bulk** (traces for Embedded zico), on the output's own thread:

```java
Function<Object[], Boolean>   // service "traces", one call per block -> stored, or false: "I do not know this session"
//  0 Integer  kind: 0 symbols and methods ("agd"), 1 trace ("trc")
//  1 String   session id
//  2 Long     trace id, high half; 0 for "agd"
//  3 Long     trace id, low half
//  4 Boolean  reset: the block starts a new session
//  5 byte[]   the body, exactly what zico would get over HTTP; owned by the receiver
```

- One thread, strictly in order. The call returns when the block is stored; the next follows then.
- `false` is an ordinary answer, neither logged nor counted as an error: the output starts a new session and sends the record once
  more, without the waits of the HTTP output.
- An exception is a failure (see Failures). As with HTTP, the record is sent once more in a new session. Whether a Span may then
  still be stored is in § 2, Seams, "Trace encoding".
- A record that is not stored by the second attempt is dropped and counted (`EmbeddedTracesDropped`).
- The body is a fresh array for each call, so it needs no copy.

### Registration, late and repeated

Beans exist only after the Agent has started, and contexts come and go.

| Service | Before the first consumer | Several consumers |
|---|---|---|
| `metrics` | nothing to keep: the first call brings the current state | all of them, each with its own state |
| `spans` | Spans have no handle and stay outside the exporter for good; the next Span has one | the oldest is active, the others wait. When it is removed, the next takes over with the next Span |
| `traces` | records wait in the output's queue, **at most 256**; more are dropped and counted (`EmbeddedTracesDropped`) | as `spans`; a change of consumer starts a new session |

All registrations of one name are kept in their order, and all changes of one name happen under one lock. The one that leaves is
always deactivated before the next becomes active. The same object provided twice is two registrations. For a name with a waiting
message, the first registration that has to wait gives it at `WARN`, once per JVM.

`traces` queues *records*, not encoded blocks. The output encodes only while a consumer is active, so nothing of the encoder's
state (symbols already sent) can get lost, and the first consumer sees a session from its beginning. This serves the startup
trace, which ends before most beans exist. While no consumer is active, `submit` never waits, where the HTTP output waits up to 1
ms for a place in the queue. After removal the queue fills again up to the same limit, so that a restarted context sees its own
start.

**Waiting records hold up nothing.** The output's thread waits until a record is there **and** the transport can take data
(`TraceTransport.canTake`), and only then takes the record from the queue; a new record, a registration and a removal wake it to
look again (`onChange` gives the transport the call for the last two). Asking before it waits for a record would not do: after a
removal the thread is usually waiting already, and would take the next context's first record without a consumer. It parks without
a lock, because records are submitted by the application's threads, also virtual ones (`BoundedQueue`). While the transport cannot
take data, `drain` returns at once, also when the consumer leaves during the wait. Otherwise one waiting record would cost the full
2 s at the JVM's exit, because `ZorkaAsyncThread.drain` waits until everything queued is processed. A consumer may still leave
between the look and the call: then the answer of the transport is "gone" (§ 2, Seams). Only a transport that says `mayWait` is
asked at all; that over HTTP does not, and its output takes records as before.

**Rejected.** Dropping early blocks: every later trace is unreadable (run). Keeping encoded blocks: the same data, larger, and the
bound would have to include all symbols ever sent. Refusing a second consumer: a second context would have to poll for its turn.

**Two trace outputs at once** (external and Embedded zico) each have their own queue, thread, encoder and session, so a slow
external zico does not hold up the embedded one. What they have in common is separated or agreed on:

- `TraceMarker` holds one "unsent" bit per output, so that a Span lost by one output is not treated as lost by the other. The bit
  belongs to the receiver (`EXTERNAL`, `EMBEDDED`; `LTraceOutput.setOutput`), not to the instance, so the old and the new output of
  a reload share one. The outputs' threads and the submitting thread may set it at the same time, so it is set under the marker's
  lock, like the ids below.
- **Ids.** A Span without a distributed context gets its ids while it is encoded, so each output would draw its own. When
  `TracerModule` creates both outputs to zico, it tells them to share (`LTraceOutput.setSharedIds`): the first encoder that needs an
  id of a Span draws its trace id and span id together and stores them, under the marker's lock, in one object of its `TraceMarker`
  that only encoders read; the other takes them from there, and so does a second attempt. No
  `DTraceContext` is made for it, because `DTraceOutput` sends to Zipkin every Span that has one. With one output to zico, always the
  case in the Standalone Agent, nothing is stored and the encoder draws ids as today. **Rejected**: giving the ids in
  `LTracer.submit` as a context whenever there are two outputs of any kind: a Standalone Agent with zico and Zipkin would then send
  Zipkin more Spans than today.
- **Refused records.** `LTracer.submit` returns false as soon as one output refuses a record, and `TraceGroupRules.submit` then
  counts `TracesDropped` and advises to raise `tracer.net.http.qlen`. The in-memory output therefore never makes it false: when its
  queue is full, it marks the Span as unsent for itself, counts it in `EmbeddedTracesDropped` and returns true. While a consumer is
  active, it warns at most once a minute that Embedded zico does not keep up; without one it only counts.
- **Exit.** `Tracer.drain` gives all outputs one common time, in the order in which they were added. `TracerModule` adds the
  in-memory one last.

### Removal and leaks

- The `Runnable` of `provide` and of `subscribe` clears the Agent's reference and its own, and returns at once. It does not wait for a call
  that is running on another thread: such a call may still arrive just afterwards, and the Adapter answers it with "nothing".
- The Adapter runs it when its context closes **and** when the context fails to start (`ApplicationFailedEvent`).
- On removal of `spans` the Agent also drops the Adapter's handles and captured objects in `AsyncTable` and in hand-offs that
  nobody has resumed. Those on thread stacks go with their frames: a frame leaves its scope through the consumer that opened it, also
  after the removal. Afterwards nothing of the Agent refers to the application's
  loader. Run (E1): the loader is collected after removal, on JDK 21 and 25.
- **Order at shutdown for `traces`**: Embedded zico removes its service first and closes its Store afterwards. A call that is still
  running may get an exception from the closed Store. The transport looks, before a call and after one that threw, whether the
  service is still registered: when it is not, its answer is "gone" (§ 2, Seams), and the record only counts as dropped: no message,
  no `BridgeErrors`, no second attempt. Records that finish later wait in the queue for the next context, or end with the JVM.
- **Agent threads** must not inherit an application's context class loader or, before JDK 24, its access control context. The
  Launcher creates one thread in `agentmain`/`premain`, before any class of the application is on a stack. The Agent starts on it
  (`ZORKA-starter`), and there the factory constructs directly. For all other threads, also an application's thread on which a
  Module Trigger fires, a second thread constructs (`ZORKA-threads`, the first one `ZORKA-starter` creates). It only runs the
  constructor, logs nothing and takes no lock of the Agent, so a request never waits for the end of the start; otherwise a
  thread that holds the lock of the Module Registry and the start, which needs that lock, could wait for each other
  (`AgentThreadFactoryLockUnitTest`). **Every** `new AgentThread` therefore goes through `AgentThreadFactory`, which in the
  Standalone Agent constructs directly, as before; `useConstructingThread()`, called on `ZORKA-starter`, switches to
  `ZORKA-threads`, and `constructDirectly()` ends it. A caller never waits forever: a failure of the constructor is thrown to it,
  and a request that `ZORKA-threads` has not taken when it ends is constructed by the caller. An interrupt does not end the wait;
  the flag is kept. A virtual caller does not park, as on JDK 25 it may miss the wake-up (JDK-8369227), here possibly while it
  holds the lock of the Module Registry: it waits with `Thread.yield()`. Users: `DaemonThreadFactory` (all pools and
  schedulers), `ZorkaAsyncThread`, `AsyncQueueCollector`, `HiccupMeter`, `HttpServer`, `TcpService`, `ZabbixActiveAgent`,
  `WriteTimeout` and the exit hook of `AgentInstance`. `AgentThreadSourcesUnitTest` refuses a plain `new Thread` and a
  `new AgentThread` outside the factory. The prototype showed that the start on this thread removes the leaks; threads created
  later are not proven (heap check after a restart, test in `AGENT-CORE`).
- `StateGaugeSet` holds queued objects strongly until the next collector cycle. That is at most `metrics.interval` and stays.

### Failures

- Every call, in both directions, catches `Throwable`: the Agent around the Adapter, a wrapper of `ServiceRegistry` around the
  Agent's services (of `SpanService` for `span-control`). The other side gets null or nothing.
- The first failure of a service is one message with the stack trace at `WARN`: `The service <name> failed: <exception>. Further
  failures are only counted (BridgeErrors).` All are counted in a new counter `BridgeErrors` of the diagnostics MBean. A service of
  the Agent has one first message for the life of the JVM; each registration and each subscription has its own, so a new one gets a
  new first message. After the removal a failure is neither logged nor counted (`ServiceFailures.close`). The exception is not kept. A failing consumer stays registered: a wrong request must not
  switch off tracing for the next. For `traces` the `BridgeTraceTransport` does this. The answer `false` of `traces` and failures
  after the removal are no failures in this sense.
- `provide` without a name or a service, and a service that its `Acceptor` cannot use, are failures too: it is not registered. For
  `spans` that is one that is no `Map` or has no valid `state`. An operation of a wrong type counts as missing and as one failure, a
  result of `begin` that is no such row as a failure of the call.
- An `Error` used to end the thread of a `ZorkaAsyncThread` (run: the output was dead for the rest of the JVM). The `Throwable`
  is caught for each item in `processItem`, so the rest of the batch is processed, and around `runCycle()` in `run()`, which
  covers `flush`; not inside `runCycle`, as `TracerTuner` overrides it. Each failure is one line with the name of the output
  (the Agent's own log counts it in `TrapsDropped`). The outputs to zico also start a new session, as Symbols that they have
  marked as sent may be in the bytes that are lost. `HttpClient` closes its connection for an `Error` too, or the next record
  would get the reply of the one before it. This also serves the Standalone Agent, where the same loss existed.

### Version check

**Choice.** One protocol number for the whole Bridge. The packaged Runtime carries it in `META-INF/zorka/runtime.properties`
together with its version, size and SHA-256. The Starter compares it **before** the start, because the start request (§ 5) follows
the same number.

| Numbers | Result |
|---|---|
| equal | normal |
| different | the Agent starts with the mapped properties only; the Spring Adapter registers nothing and is not an expected output; one message names both versions |

**Reason.** Both sides are built and released together, so a difference is always a packaging mistake (one version overridden in
the build). A number per service could never say more. **Rejected.** Comparing version strings: every patch release would count as
different.

### Needs of the other designs

| Need | From | Served by |
|---|---|---|
| `subscribe(rows)` with an end `Runnable`, first set before it returns | metrics § 7 | `metrics` |
| changes at most once per interval, one call at a time, on the Agent's scheduler | metrics § 7 | periodic calls |
| never under the store's lock; exceptions caught and logged once | metrics § 7 | periodic calls, Failures |
| several registries and contexts | metrics § 7 | several consumers of `metrics` |
| suppliers read by any thread; they refer to nothing of the application | metrics § 7 | row content, nothing to add |
| JVM metrics declared at the start unless `<reserved>.metrics.enabled` is `false` | metrics § 8 | expected output `metrics` (§ 5) |
| all of `ToAdapter` | tracing § 10 | operations of `spans` |
| `ids`, `spanGroups` of `ToAgent` | tracing § 10 | operations of `span-control` |
| `active(state)`, also as an output of the tracer | tracing § 10, point 14 | registration of `spans` with its `state`; expected output `spans` (§ 5) |
| the thread's tracer is disabled in every call, also from `pop()` and `asyncEnded` | tracing § 10 | quiet thread |
| no reference to the Adapter or its objects after a Span ends or a context closes | tracing § 10 | Removal and leaks |
| the first active context wins, the next may register when it closes | tracing point 14 | oldest active, others wait |
| one volatile read per place without a consumer | tracing § 10, point 16 | `SpanConsumer` slot |
| propagation decided at run time instead of at the Modules' start | tracing point 9 | in the Embedded Agent `TracerModule.dtraceEnabled()` answers true while the tracer is on; the injection and extraction processors of `zorka-core` read the `SpanConsumer` slot. No other Module changes; the instrumentation packages may not import `zorka-core` |
| direct Zipkin output off beside an active Adapter, in every trace mode | tracing point 15 | the output takes no Span while a service `spans` is registered, in either state; one warning (§ 5) |
| `agd` and `trc` as `byte[]`, with session, trace id, reset; in order; one thread | zico spec, points 9–12 | `traces` |
| traces from before the bean exists | PROTO-JAR § For DESIGN-ZICO | queue of 256 records |
| a new session after a context restart, or on request | PROTO-JAR § For DESIGN-ZICO | new session per consumer, the answer `false` asks for one |
| no Span and no metric of `/zico/**`, also when the application sets `http.trace.exclude` | zico spec, point 14 | start request, `ownPaths` (§ 5) |
| classes of Embedded zico are not instrumented | zico spec, point 14 | the Embedded Agent adds `com.jitlogic.zico.**` to the fixed exclusions of the tracer |
| order at shutdown | zico spec, point 9 | Removal and leaks |
| whether an exception of `traces` means that nothing was stored | open for the zico design, points 9 and 12 | counts as "may be stored" until that design promises all or nothing (§ 2, Seams) |
| which thread indexes | zico spec, point 9 | the output's own thread, inside the call of `traces` |
| both outputs at the same time, the same ids, no waiting for each other | zico spec, point 12 | "Two trace outputs at once" |
| autotune directory as an output that needs the full tracer | `ZTX-TOOLS` | expected output `tuner` (§ 5) |
| `zorka-common` in the application | zico spec, point 10 | relocated copy (§ 2) |

State of the siblings: the user has accepted metrics and tracing; zico has only its Spec. If one of them needs more, it changes this
section in its own Worktree, as the Spec of this Issue says. Payloads are described there and never copied here.

## 4. Configuration

### Switch

`zorka=true` and `zorka.enabled=true` mean the same. The first property source in Spring's order that has one of them decides, so
`ZORKA_ENABLED=false` in the environment beats `zorka: true` in `application.yml`. Within one source `zorka.enabled` wins, and
different values give a message. Values are those Spring converts to a boolean (`true`, `yes`, `on`, `1`, …); an empty value
(`--zorka`) is true, anything else is a message and off. Default: off. While off, the Starter does nothing else: it reads no other
key and extracts no file.

### Reading Spring's `Environment`

**Choice.** The Starter walks the enumerable property sources in Spring's order and takes the names that begin with `zorka.`,
exactly as written. The value of a name is `Environment.getProperty(name)`, so profiles, imports, precedence and placeholders are
Spring's. Indexed names (`zorka.http.trace.exclude[0]`) of the first source that has the list become one value, joined with
commas.

**Reason.** Run (E2, 3.5.16 and 4.2.1): upper case (`zorka.log.com.example.MyClass`), values that are also prefixes
(`zorka.tracer` next to `zorka.tracer.net.http.url`), a list in a profile that replaces the list of `application.yml`, `yes`,
imports, system properties and command line arguments all arrive as expected.

**Rejected.** Boot's `Binder` on `zorka` as a map: it loses `tracer` and the levels below `log` when a key is both value and
prefix, mixes the lists of two sources, and leaves unresolvable placeholders in the text without a word (run). Typed
`@ConfigurationProperties`: the Agent has more than 250 keys, and Modules and Extensions add their own.

Limits, for the guide: relaxed spellings (`zorka.tracer.min-trace-time`) are not Agent keys; sources that cannot be enumerated are
not seen; values that a library decrypts only when the context is created (Jasypt) arrive encrypted.

### Key mapping

**Choice.** One rule:

> `zorka.<rest>` sets the Agent key `zorka.<rest>` if that key is on the closed list below. Otherwise it sets the Agent key
> `<rest>`.

The closed list is every key with the prefix `zorka.` that the Agent reads:

| Group | Keys, without `zorka.` |
|---|---|
| general | `hostname`, `version`, `prefix`, `diagnostics`, `diagnostics.mbean`, `mbs.autoregister`, `ext.dir`, `scripts.dir` |
| log | `log.console`, `log.dir`, `log.exceptions`, `log.file`, `log.file.num`, `log.file.path`, `log.file.size`, `log.fsync`, `log.level`, `log.syslog`, `log.syslog.addr`, `log.syslog.facility` |
| HTTP server | `http`, `http.addr`, `http.port`, `http.tls`, `http.keystore`, `http.keystore.pass`, `http.keystore.type`, `http.truststore`, `http.truststore.pass`, `http.truststore.type`, and names that begin with `https` (only for the warning about obsolete keys) |
| pools | `req.queue`, `req.threads`, `req.timeout` |
| instrumentation | `retransform.match.methods`, `spy.compute.frames`, `spy.custom.resolver`, `spy.expanded.frames` |

Exceptions, complete:

| Written | Effect |
|---|---|
| `zorka`, `zorka.enabled` | the switch; no Agent key |
| `zorka.adapter.*` | keys of the Spring Adapter; never handed to the Agent |
| `zorka.include` | refused, see below |
| `zorka.home.dir`, `zorka.agent.jar` | settings of a Standalone Agent, ignored with one message |
| `zorka.tracer.type=streaming`, in any case | refused, because zico does not support the Streaming Tracer yet: dropped with one message and counted in `ConfigErrors`, so the Local Tracer runs. `local` and other values pass |

The exceptions hold for both written forms: `ZORKA_INCLUDE` or `ZORKA_TRACER_TYPE` do the same, and the message shows the name as
written.

**Two names for one key** (`zorka.hostname` and, by the rule, `zorka.zorka.hostname`): the shorter one wins, and a property wins
over an environment variable. The winner is chosen before its value is checked, so a refused value of a property is not replaced by
that of the variable.

The mapping is `KeyMapping` of the Runtime. It logs nothing: it keeps its messages, and for each Agent key the name the user wrote.

**Reason.** The rule needs no knowledge of the other keys, so keys of new Modules and Extensions work at once. The list is
short, and a unit test (`KeySourcesUnitTest`) keeps it complete: it scans the sources for keys with the prefix, like the existing
test that looks for plain threads.

**Check.** The same test runs every known key (`known-keys.txt`, see "Environment variables") through the rule: each can be
reached, and no two keys share an environment variable name.

**Rejected.** Doubling the prefix (`zorka.zorka.hostname`): correct and unreadable. A list of all keys: it would refuse those of
Extensions.

Consequences:

- A log level for a package whose name is on the list (`file`, `console`, `dir`, …) cannot be written, because `zorka.log.file` is
  the switch of the log file. No real package is called like that.
- `zorka.syslog` maps to `syslog`. Neither key is read by any code; the log output to syslog is `zorka.log.syslog`.
- `-Dzorka.tracer.full.trace` and the environment variable `ZORKA_KVK` are read past the configuration (`MainSubmitter`,
  `UtilLib`). They work only in these forms.
- An unknown key is passed on, as the Agent does today, because it may belong to an Extension.

Examples:

| # | Property | YAML | Environment variable | Agent key |
|---|---|---|---|---|
| 1 | `zorka.tracer=false` | `zorka.tracer: false` | `ZORKA_TRACER` | `tracer` |
| 2 | `zorka.tracer.net.http.url=http://zico:8640` | below `zorka:`, `tracer.net.http.url: …` | `ZORKA_TRACER_NET_HTTP_URL` | `tracer.net.http.url` |
| 3 | `zorka.log=INFO` | `zorka.log: INFO` | `ZORKA_LOG` | `log` |
| 4 | `zorka.log.com.example.MyClass=DEBUG` | `zorka.log.com.example.MyClass: DEBUG` | only lower-case names: `ZORKA_LOG_COM_EXAMPLE` | `log.com.example.MyClass`; `log.com.example` |
| 5 | `zorka.log.file=true` | `zorka.log.file: true` | `ZORKA_LOG_FILE` | `zorka.log.file` |
| 6 | `zorka.log.file.size=8m` | `zorka.log.file.size: 8m` | `ZORKA_LOG_FILE_SIZE` | `zorka.log.file.size` |
| 7 | `zorka.http=true` (HTTP server of the Agent) | `zorka.http: true` | `ZORKA_HTTP` | `zorka.http` |
| 8 | `zorka.http.trace.exclude=/health,~/static/.*` | a list below `zorka.http.trace.exclude:` | `ZORKA_HTTP_TRACE_EXCLUDE` | `http.trace.exclude` |
| 9 | `zorka.http.tls=true` | `zorka.http.tls: true` | `ZORKA_HTTP_TLS` | `zorka.http.tls` |
| 10 | `zorka.agent.attrs.env=PROD` | `zorka.agent.attrs.env: PROD` | `ZORKA_AGENT_ATTRS_ENV` | `agent.attrs.env` |
| 11 | `zorka.spy.dump=~com.example.*` | `zorka.spy.dump: …` | `ZORKA_SPY_DUMP` | `spy.dump` |
| 12 | `zorka.spy.compute.frames=false` | `zorka.spy.compute.frames: false` | `ZORKA_SPY_COMPUTE_FRAMES` | `zorka.spy.compute.frames` |
| 13 | `zorka.syslog=true` | `zorka.syslog: true` | `ZORKA_SYSLOG` | `syslog` (without effect) |
| 14 | `zorka.hostname=orders-1` | `zorka.hostname: orders-1` | `ZORKA_HOSTNAME` | `zorka.hostname` |
| 15 | `zorka.spring.startup.instrument=false` | `zorka.spring.startup.instrument: false` | `ZORKA_SPRING_STARTUP_INSTRUMENT` | `spring.startup.instrument` |
| 16 | `zorka.adapter.runtime.dir=/var/tmp` | below `zorka:`, `adapter.runtime.dir: /var/tmp` | `ZORKA_ADAPTER_RUNTIME_DIR` | none, the Spring Adapter's |

### Reserved prefix

**Choice.** `zorka.adapter.`, named after the Spring Adapter. `<reserved>.` in the other design documents stands for it.

**Reason.** No key of the inventory begins with `adapter` or `zorka.adapter`. Module ids and Probe Groups give key prefixes too,
so the unit test of the closed list also refuses a Probe Group called `adapter`, and the guide for Extensions names the prefix as
reserved. **Rejected.** `zorka.spring.`, `zorka.metrics.`, `zorka.tracer.`, `zorka.agent.`: Agent keys begin with each of them.

Keys of this design: `zorka.adapter.runtime.dir` (§ 6). The others are defined by their own designs. All get Spring configuration
metadata.

### Defaults

`EmbeddedConfig` builds the configuration from the bundled `zorka.properties`, unchanged, and four layers over it, each winning
over those before:

1. `embedded.properties` of the Runtime: the fixed values that differ from the bundled file or from the code;
2. the computed values, which depend on the host or on other settings: `tracer.net`, `tracer.tuner`, `zorka.log.console`,
   `zorka.hostname`;
3. the `defaults` of the start request: `agent.attrs.local.service`;
4. the mapped keys.

`tracer` is in none of the first three: `EmbeddedConfig` decides it as its last step, over all layers, as "off" also wins over a
written `true` (§ 5). Together:

| Agent key | Standalone | Embedded | Why |
|---|---|---|---|
| `zabbix` | yes | **no** | opens port 10055 |
| `zorka.log.file` | yes (code) | **no** | writes below the home directory |
| `zorka.log.console` | no (code) | **yes**; no when `zorka.log.syslog` is on, or `zorka.log.file` is on and `zorka.log.dir` is set | the only output left. The logger setup has room for one output, and the console comes last: it would leave the log file empty. An explicit `zorka.log.console` wins |
| `log` | `INFO` | **`WARN`** | about 1000 lines at `INFO` during a start (run). One line from `zorka` reports the start in any case (§ 5) |
| `tracer` | no | **set at the start** from the expected outputs (§ 5) | on when somebody receives traces |
| `tracer.net` | yes (code), to `127.0.0.1:8640` | **no**; yes when `tracer.net.http.url` is set | an external zico counts only when configured. An explicit `zorka.tracer.net=true` gives the Agent's default address |
| `tracer.min.trace.time` | 1000 ms (code) | **0** | with 1000 ms a developer sees none of the ordinary requests |
| `tracer.tuner` | yes (code) | **no**; yes when `tracer.tuner.dir` is set | writes below the home directory (`ZTX-TOOLS`). An explicit `true` without a directory excludes in memory only. With the tracer off it is **no**, unless `zorka.tracer.tuner` was written |
| `zorka.hostname` | `${$USER}.${$HOSTNAME}` | **`HOSTNAME`** from the environment, else the host part of the JVM's runtime name, else `zorka` | there is often no `USER` in a container; no lookup of its own |
| `agent.attrs.local.service` | – | **`spring.application.name`**, when it is set | the attribute that zico shows and filters as Service |

Everything else stays as bundled or coded. Notable among these: `prometheus`, `prometheus.push`, `influxdb`, `opentsdb`,
`graphite`, `zabbix.active`, `tracer.zabbix`, `tracer.output.zipkin`, `zorka.http`, `zorka.log.syslog` are off;
`zorka.diagnostics` is on (an MBean, no port); `http.trace.exclude` keeps the coded default (`/favicon.ico,/actuator/prometheus`),
not the longer list of the distribution's template.

For the computed values a setting is **on** when it is `true` or `yes` in any case, and a blank `tracer.net.http.url`,
`tracer.tuner.dir` or `zorka.log.dir` counts as not set. An unreadable `zorka.log.file` is dropped while mapping (below), so
the embedded `no` holds; an unreadable `zorka.log.syslog` counts as off here. The console stays with both.

**With `zorka=true` alone** this leads to:

- no listening port: the only services that open one are Zabbix, `zorka.http` and through it Prometheus; all off;
- no outgoing connection: every push output, active Zabbix, syslog and `tracer.net` are off;
- no file outside the temporary directory: see "Files".

**`tracer.min.trace.time` = 0** is a compromise. An external zico then gets every request, which can be much for a busy service;
whoever sends to a central zico sets it, and the guide says so next to `tracer.net.http.url`. The value holds for Micrometer
Tracing by the same rule (`spring-embed-tracing.md`, point 7). With 0 no span is held back or dropped there for its time. A higher
value set for a central zico also takes the short requests out of the tracing backend; the guide says that in the same place.

### YAML

- A key that is a value and a prefix cannot be a nested block with a value. Either dotted keys (`zorka.tracer: true` next to
  `zorka.tracer.net.http.url: …`, also inside a `zorka:` block), or for the switch `enabled`:

  ```yaml
  zorka:
    enabled: true
    tracer.net.http.url: http://zico:8640
    log: INFO
    log.com.example: DEBUG
  ```
- `yes`, `no`, `on` and `off` arrive as `true` and `false`, which the Agent understands.
- Lists become comma-separated values. An item that contains a comma cannot be written, as in `zorka.properties`.

### Substitution

**Choice.** Only Spring's `${…}`, resolved before the Agent sees the value. Mapped values are literal for the Agent: it never
substitutes in them. The Agent's own forms stay for its bundled defaults.

- `${$ENV}`, `${@property}` and `${&key}` in a `zorka.*` value are detected **before** Spring resolves it. Left alone,
  `${$HOSTNAME:x}` silently becomes `x`, because Spring looks for a property called `$HOSTNAME` (run). The key is dropped, and the
  message names the Spring form.
- A placeholder that Spring cannot resolve drops that key with a message; the start goes on.
- Text that must contain `${` is written `\${…}` (run on both lines).

In the Agent a layer is a `ConfigLayer`: `of(Properties)` for values with the Agent's forms, `literal(Map)` for values that are
taken as they are. `new AgentConfig(layers, names)` puts them over the bundled `zorka.properties` in their order; the last layer
that has a key also says whether it is literal (`ZorkaConfig.isLiteral`). `ZorkaConfig.get` returns a literal value without
substituting, so every typed getter and `mapCfg` does too, and a `${&key}` in a bundled value gets the literal text. `setCfg`
does not change whether a key is literal. The one place that formats a configured value a second time is the thread dumper: a
literal `jvm.thread.dumper.log.path` goes to `ZorkaLib.rollingFileTrapper` as a `File`, which is not formatted. Such a
configuration reads no `include`, drops a `zorka.home.dir` of a layer, and `reload()` leaves it as it is.

### Environment variables

Spring finds `ZORKA_TRACER_NET_HTTP_URL` by itself when some other source has `zorka.tracer.net.http.url`. For variables that
stand alone the Starter passes all `ZORKA_*` names on, and `KeyMapping` looks each of them up, in this order:

1. the exceptions of the key mapping (`ZORKA_ENABLED` and `ZORKA_ADAPTER_…` are left out without a message);
2. the environment form of each **known key**: the property name in upper case, dots as underscores. The keys are listed in the
   resource `known-keys.txt` of the Runtime, one Agent key per line, which is read only when there is a variable. So
   `ZORKA_LOG_FILE` is the switch of the log file, never a level for the package `file`;
3. the open maps with lower-case names: `ZORKA_LOG_…`, `ZORKA_AGENT_ATTRS_…`, `ZORKA_METRICS_FILTER_INCLUDE_…`,
   `ZORKA_METRICS_FILTER_EXCLUDE_…` and `ZORKA_<GROUP>_INSTRUMENT`. What follows `ZORKA_` becomes the key, in lower case with
   dots;
4. any other name is ignored without a message.

`KeySourcesUnitTest` fails when a getter of the Agent reads a key that is missing in `known-keys.txt`. It finds keys written as
a literal or a constant; keys that are read below a prefix, or from a map, are entered by hand. Variables for keys of Extensions,
and for numbered keys above those in the file, work only when another Spring source names the key.

Kubernetes adds variables for every service: `ZORKA_PORT`, `ZORKA_SERVICE_HOST`, `ZORKA_PORT_8640_TCP_ADDR` for one called
`zorka`, `ZORKA_HTTP_PORT=tcp://…` for `zorka-http`. The first fit no key; the second would be `zorka.http.port`, and for a
service `zorka-log` a log level. Rule: when `<N>_SERVICE_HOST` and `<N>_SERVICE_PORT` both exist, all names that begin with
`<N>_SERVICE_` or `<N>_PORT` belong to Kubernetes and are not looked at, neither here nor as the value of a `zorka.*` name from
another source.

### `include`, files, Extensions

- **`zorka.include`** is refused: `zorka.include is not supported here. Use spring.config.import.` An included file would bring
  back the Agent's own syntax, precedence and substitutions.
- **Extensions** work only with an explicit directory: `zorka.extensions=…` together with `zorka.ext.dir=/path`. Without the
  directory: one message, no Extension.
- **Files.** `AgentConfig` gets no home directory. Whatever would lie below it:

| Reader or writer | Standalone | Embedded |
|---|---|---|
| `zorka.properties` | `<home>` | not read |
| log file (`FileTrapper`) | `<home>/log`; `zorka.log.dir` does not move it | off; with `zorka.log.file=true` in `zorka.log.dir`, which must be set, else a message and no file |
| `jvm.thread.dumper` | `${zorka.log.dir}/thread-dumps.log` | off by default as today; needs `jvm.thread.dumper.log.path` or `zorka.log.dir` |
| tuner (`ZtxMatcherSet`, `TracerTuner`) | `<home>/tuner` | nothing read or written without `zorka.tracer.tuner.dir` |
| `spy.dump` | `<home>/dump` | needs `zorka.spy.dump.dir` (new key), else a message and no dump |
| Extensions | `<home>/ext` | `zorka.ext.dir` only |
| `scripts` (obsolete) | counted for a warning | not looked at |
| file methods of `ZorkaLib` for Extensions | relative to `<home>` or the log directory | the given path; a relative one is relative to the working directory. A file trapper whose formatted path still refers to `zorka.log.dir`, which is not set, is refused with a `ZorkaConfigException` |

Whoever needs a home directory and finds none calls `ZorkaConfig.missingDir(key, dirKeys…)`:

> `<key> has no effect: there is no home directory. Set <dirKey> [or <dirKey>].`

It is logged as an error, counted in `ConfigErrors`, once for each key and configuration object. A file trapper of `ZorkaLib` has
no key and is named by its id (`missingDirFor`). Readers ask `ZorkaConfig.homeFile(name)`, which is null without a home
directory, so no code falls back to the working directory silently; only `LegacyConfig` (`.bsh` files) and `ZorkaLib.loadCfg`
join a name to the home directory themselves, behind a null check. An empty directory key counts as not set. A path may refer
to the log directory through another key, so `ZorkaConfig.needsMissingLogDir` looks at the formatted one. Without a home
directory nobody has prepared the directory of a log file, so `zorka.log` and the file trappers of `ZorkaLib` create it
(`ZorkaConfig.makeLogParentDirs`); the tuner and the dump create theirs anyway. When the directory of `zorka.log` cannot be
created or written to, that is a counted error and there is no `FileTrapper`, which would drop every message without a word; if
neither syslog nor the console is on, the messages go to the console. The same holds for a syslog address that cannot be used (a
name that does not resolve, a port that is no number or out of range): a counted error, no syslog output, and the console when no
other output is on. When `initLoggers()` installs no output at all, the
messages are dropped, those held since the start too. With several outputs on, each of them gets the messages held since the
start; later ones go only to the last one.

### Errors

`KeyMapping` remembers for each Agent key the name the user wrote and hands that function to `AgentConfig`. Messages of
`zorka-common` and `zorka-core` that name a configuration key ask `ZorkaConfig.nameOf`; without names, as in the Standalone
Agent, every text stays as it was. The words "in zorka.properties" are written only with a home directory. Classes without a
configuration get the name from their creator: `MetricStore` (for `StoredMetric` and `StateGaugeSet`), `MetricCollector`,
`ZabbixTraceOutput`. The static `TraceGroupRules` asks the `LTracer` it submits to, which gets the names from `AgentInstance`. The
hints that Modules pass to `obsolete` and their other prose keep the Agent keys. Log levels (`log`, `log.*`, `zorka.log.level`)
are checked while mapping, because the logger setup throws on an invalid one today: it takes `TRACE`, `DEBUG`, `INFO`, `WARN` and
`ERROR` in any case (`ZorkaLogLevel.loggerLevelName`), **not `FATAL`**. A valid one is handed on in upper case; an invalid one is
dropped with a message and counted in `ConfigErrors`.

A key with a boolean or a whole number as its default in `embedded.properties` is checked while mapping too. Without the check
a Module would fall back to the default in its code, which is the one of the Standalone Agent: `zorka.zabbix=maybe` would open
port 10055. A boolean is what `ZorkaConfig.boolValue` reads (`boolCfg` uses it), a number what `longCfg` reads. An unreadable
value is dropped with a message and counted once, so the computed or embedded default holds; a variable for the same key does
not replace it (two names for one key, above). Every other key falls back to the default in the code when it is read.
`zorka.tracer` has no such default and is checked as a boolean all the same: an unreadable value counts as not set, so the
expected outputs decide (§ 5).

No configuration mistake stops the application; the worst case is an Agent that does not start, with its reason.

**Changes in** `AgentConfig` and `ZorkaConfig` (layers, no home directory, literal values, names), `AgentInstance.getTracerMatcherSet`
and `ZtxMatcherSet` (no directory), `SpyClassTransformer` (dump directory), `ExtensionManager` (no default directory),
`LegacyConfig`, `ZorkaLib` and Module `jvm` (no home directory). For the Standalone Agent each keeps its result, because it has a
home directory and gives no names.

## 5. Start

### The two entries

```java
// Launcher, system loader, JDK types only
public final class ZorkaLauncher {
    public static void premain(String args, Instrumentation inst);     // -javaagent
    public static void agentmain(String args, Instrumentation inst);   // Launcher-Agent-Class
    /** Called by the Starter, through reflection. @return {state, detail}, see "Messages" */
    public static String[] start(Map<String, Object> request);
}

// Runtime, bootstrap loader
public final class EmbeddedAgent {
    public static final String ALREADY_STARTED, STANDALONE_PRESENT;   // compile-time constants, one line each
    /** @return null, one of the two constants, or the reason of a failure in one line, see below */
    public static String start(Instrumentation inst, Map<String, Object> request);
}
```

`EmbeddedAgent.start` never throws. Its answers:

| Answer | Meaning | Printed by the Runtime |
|---|---|---|
| null | the Agent runs | the start line |
| `ALREADY_STARTED`, `STANDALONE_PRESENT` | refused by its guard (see "Guard"); nothing was touched | nothing: the caller decides what to say |
| any other text | the start failed and was undone | the `ERROR` message with the stack trace, also when a class of the Runtime cannot be linked; nothing only when there is no memory left to print it |

Every public static field of this class is a compile-time constant, as the callers are in another class loader.

| Request key | Type | Content |
|---|---|---|
| `properties` | `Map<String, String>` | `zorka.*` names as written, values resolved by Spring |
| `environment` | `Map<String, String>` | `ZORKA_*` variables without a property of that name |
| `defaults` | `Map<String, String>` | values the Starter knows: `agent.attrs.local.service` |
| `ownPaths` | `Set<String>` | URI patterns of the Adapter's own pages (`/zico/**` with context path and base path). They are excluded in addition to `http.trace.exclude`, for Spans and metrics |
| `expected` | `Set<String>` | outputs the application's side expects to register: `metrics`, `spans`, `traces` |
| `application` | `String` | name for messages |
| `protocol` | `Integer` | § 3, Version check |
| `resources` | `JarFile` | added by the Launcher: the open Runtime |

### Sequence with `java -jar app.jar`

1. The JVM reads `Launcher-Agent-Class` in the manifest and calls `ZorkaLauncher.agentmain` before `main()`. The Launcher stores
   the handle, creates the thread `ZORKA-starter`, which waits, and returns.
2. Boot's `JarLauncher` creates its class loader and calls the application's `main()`.
3. Spring Boot prepares the `Environment`: profiles, Config Data, imports, command line.
4. `ApplicationEnvironmentPreparedEvent`: Boot's own listener for post-processors runs at `HIGHEST_PRECEDENCE + 10`, the Starter's
   listener at `+11`, Boot's logging at `+20`. The orders are the same in 3.5 and 4.x.
5. The Starter returns at once when: the environment belongs to a Spring Cloud bootstrap context (it has a property source called
   `bootstrap`; Spring Cloud uses the same test, read in 4.3.0 and 5.1.1), Spring's ahead-of-time processing runs
   (`spring.aot.processing`), or the switch is off.
6. It looks for a Standalone Agent, before anything else: `com.jitlogic.zorka.agent.AgentMain` through the system loader, whose
   search includes the bootstrap path, without initializing it. When it is there, the Starter prints "Standalone Agent present"
   and stops. Otherwise it reads the keys, finds the expected outputs, and calls `ZorkaLauncher.start` on the system loader's class.
7. The Launcher checks that nothing was started before, extracts the Runtime (§ 6), appends it to the **bootstrap** search, and
   runs `EmbeddedAgent.start` on `ZORKA-starter`. The caller waits.
8. `EmbeddedAgent` checks its own guard (see "Guard"), with JDK types only, and hands over to `EmbeddedStart`, which
   - sets the resource source over the `JarFile` of the request, which stays open;
   - lets a thread of its own construct the Agent's threads (`AgentThreadFactory.useConstructingThread()`, § 3);
   - maps the configuration (`EmbeddedConfig`) and prints its messages;
   - sets the levels of the loggers. Until the log outputs exist, messages are collected and printed later whatever `zorka.log`
     says, so the levels must be known before anything is logged;
   - calls `AgentInstaller.install`:
     1. class lookup, `AgentInstance` with the `SpyRetransformer` passed in;
     2. loggers initialized;
     3. unless `spy=no`: `JdkModuleOpener`, submitter and tracer set, transformer registered;
     4. `AgentInstance.startModules()`: Zabbix Keys, Extensions, Modules, diagnostics, exit flush;
     5. Module Triggers replayed for the loaded classes;
     6. one pass over the loaded classes.

   Any `Throwable` in step 8 is a failed start: `AgentInstaller.undo` removes the transformer, shuts the `AgentInstance` down
   (Modules, outputs, exit hook) and takes submitter and tracer away; then threads are constructed directly again. Classes woven
   meanwhile keep their code, which does nothing and logs nothing. MBeans, opened JDK packages and idle daemon threads stay.
   When `EmbeddedStart` itself cannot be linked, or its handling of the failure fails, `EmbeddedAgent` prints the message with
   JDK types only. The reason is always the first exception; a later one is suppressed in it.

   Steps 1 to 4 are code of `AgentInstaller`; steps 5 and 6 are `LoadedClasses`, passed in as the step after the Modules.
   `AgentMain` passes none. It passes a `RealSpyRetransformer` as today, `EmbeddedAgent` a `DeferredRetransformer`.
9. One line reports the start. The Starter returns, Spring sets up logging, creates the context, and loads all further classes
   with the Agent in place.
10. Beans of the Spring Adapter register at the Bridge. At `ApplicationReadyEvent` the Adapter calls `ready`.

With **`-javaagent`** (plugins, IDEs, class path starts) step 1 is `ZorkaLauncher.premain` and step 2 the plain `main()`.
Everything else is the same.

**Without a Launcher** the JVM starts the application directly, so step 1 does not happen. Steps 2 to 6 are the same. At step 6 the
Starter finds one of these, in this order, prints the message of that name from "Messages", and the application runs normally:

| Found | Case | Message |
|---|---|---|
| `AgentMain` | a Standalone Agent is attached, with or without a Launcher | "Standalone Agent present" |
| no module `java.instrument` in the boot layer | reduced runtime image | "no instrumentation module" |
| no `ZorkaLauncher` in the system loader or one without a handle, and the Starter's jar lies in a directory `BOOT-INF/lib` | exploded jar started with `JarLauncher` | "exploded jar" |
| the same, Starter's jar anywhere else | started by class name, IDE, or a jar packed without the plugin | "agent not in this JVM" |
| handle present, but the Runtime cannot be written | temporary directory not writable | "directory not writable" |

### Order in the installer

**Choice.** `AgentInstaller` registers the transformer before the Modules start, for both Agents. There is one order and no
setting for it.

**Reason.** Modules request a retransformation for every definition they add. Requests made before the transformer is registered
do nothing, so Modules in `modules` would lose their Probes on classes that are loaded already: JDK classes, classes of an earlier
`-javaagent`, and in the Embedded Agent much of the application. Submitter and tracer are set before the transformer is registered,
so no woven class runs without them. The Standalone Agent has had this order since `009-SPRING-EMBED/STANDALONE-MODULE-DEFS`;
before, it started the Modules first (found in the prototype).

**Requests during the pass.** `AgentInstance`, `SpyClassTransformer`, `SpyLib` and `TracerTuner` keep the `SpyRetransformer` they
were constructed with. So the object is never exchanged; `DeferredRetransformer` changes its behavior instead:

- until the pass is done it collects all requests in their order: by definition, by class name (tuner) and
  `retransformWhenLoaded`. `isEnabled` and `getAllLoadedClasses` answer as the `RealSpyRetransformer` behind it;
- when the pass selects its classes, it first drops the requests by definition collected so far and then reads the definitions. In
  this order each dropped request is covered by the pass, as `SpyClassTransformer.add` stores a definition before it asks. The
  other requests, and all that arrive later from any thread, stay;
- at the end, also when the pass fails, is cut off by the clock or does not run (`spy=no`), it hands what it holds to
  `RealSpyRetransformer`, after the rest of the pass, and from then on passes every call through. The waiting time of
  `retransformWhenLoaded` begins only then;
- it hands each request over as a task for the background thread (`ZORKA-retransform`) and scans nothing itself. A scan matches
  classes on the calling thread, may load classes and so wait for the lock of the Module Registry, whose holder may be making a
  request at that moment. It also keeps the scans out of the time of the start;
- collecting, dropping and handing over happen under one lock of its own, under which neither the transformer's lock nor that of the
  Module Registry is taken. So no request falls between the two states, and collected requests keep their order. A request made
  after the opening may be carried out before a collected one. That does no harm: every retransformation weaves the definitions of
  its moment;
- when the pass fails, the dropped requests are given back and carried out first: nothing else would weave their classes. The
  failure is one message at `ERROR`, and the start goes on;
- when the start fails before the step, it stays collecting. Nothing refers to it after `AgentInstaller.undo`.

**Rejected.** Exchanging the retransformer after the pass: four classes hold it, and one that is forgotten collects requests forever.

### Loaded classes

At the event about 1100 to 1250 classes of Spring, the application and its libraries are loaded, and about 2000 of the JDK (run).

**Choice.** Synchronously, once, before the Starter returns:

1. Replay the Module Triggers for all loaded class names, so that the Modules exist and their definitions are known. The clock
   starts after it.
2. Select the classes that match a Spy definition, and **the application's own classes**: those with the code source of the main
   class (`BOOT-INF/classes`, `target/classes`). Interfaces and classes the JVM cannot change are left out. The definitions are the
   current ones and those of the requests just dropped: classes of a removed or replaced definition may be woven already and match
   no current one.
3. Retransform them in blocks of 250, in this order: classes that match a Spy definition, the main class, the other own classes.
   So what the clock may cut off is own classes without a Probe. Within a group the order of the JVM is kept. A block that fails is
   halved until the bad class is alone; that class is left out with a message at `DEBUG`.
4. After each block look at the clock: when the pass has used **500 ms**, the rest goes to `RealSpyRetransformer` in the same
   blocks, in the background. So the first block is always done before the start returns. The 500 ms cover selecting and
   retransforming, not the replay.

**The main class** is found without a setting: the class of the topmost frame called `main` on the stack of the live thread `main`,
which waits for the start. Below it may be the `main` of `JarLauncher`. Every loaded class of that name counts that has a class
loader and a code source; with DevTools there may be two. Own classes are those of a class loader whose code source has the same
location, compared as text.

- Without such a thread, frame or class (the thread `main` has ended or is no longer in a `main` method) there are no own classes;
  classes with a Probe are still done.
- In a test run the main class is that of the test tool, in a war that of the server: their classes are the "own" ones, and those
  of the application are not. Accepted: classes loaded after the start are not concerned.

| Measured (E5; select + retransform) | 200 own classes | 1000 own classes |
|---|---|---|
| 3.5.16, JDK 21 | 160 to 305 ms | 475 ms |
| 4.2.1, JDK 25 | 177 to 263 ms | 423 ms |

These runs used one block. Blocks add about one pause each, measured in the prototype at 16 ms for a single class.

`LoadedClasses` writes these times at `DEBUG` (`zorka.log.com.jitlogic.zorka.embedded.LoadedClasses`), with the number of
classes, blocks, classes left for the background and refused classes.

**Budget.** 500 ms for the pass, enough for 200 own classes with a margin. The goal for the whole start, extraction included, is 1
s with 200 own classes. Runs of the prototype took 414 to 1044 ms, with its checks and its `INFO` log on a shared host. The whole
start is not cut off by a clock; the start line reports it.

**Reason.** The main class and what it touches are often controllers, configuration with `@Bean` methods, or annotated methods;
the developer expects them in the trace. Most of the other loaded classes belong to Spring and match only the tracer: about 1000
classes for up to one second (run) and Method Calls hardly anybody needs.

**Rejected.** Today's `RealSpyRetransformer` for the pass: one class per call and 100 ms of sleep after each. All classes the
tracer matches: see above. A hard limit on the number of classes: the clock says the same and loses nothing.

**Annotated methods need the original class file.** Run: `@Trace` on a method of the main class had no effect, although the class
was retransformed. The JVM does not keep `CLASS`-retention annotations of a class that no agent changed while it was loaded: in the
class file it offers for retransformation the constant pool still has their names, but the attributes `RuntimeInvisible…` are gone.
With the bytes read from the application's class loader (`getResourceAsStream`) the annotation worked (both lines). So:

- `LoadedClasses` reads the files of own classes, those with a Probe too, before their block is retransformed, in the foreground as
  in the background; never inside the transformer. The first retransformation needs the file already: the handler's answer for a
  class, also an empty one, is kept. The reading counts for the clock;
- `OriginalClassFiles` keeps the bytes for later retransformations, whoever starts them, and only of files with an attribute
  `RuntimeInvisible…`; for all others the JVM's bytes have everything. The class is the weak key, so nothing holds its class loader;
- `SpyClassTransformer` gives the kept file to the annotation handlers only. The class is woven from the JVM's bytes;
- a file that the class loader does not give is named at `DEBUG`; the annotations of that class have no effect.

Run in a forked JVM on JDK 17, 21 and 25 (`EmbeddedLoadedClassesIT`): annotated methods of the main class and of another own class
count each call once after the pass, after a second retransformation that the Agent did not start and after a third that it did.

**Lost for good**: calls before the event, methods that are on a stack at that moment until they are called again (`main()`
itself), classes that the JVM refuses, and annotations in *libraries* loaded before the start.

### Guard: one Agent per JVM

The state lives in the Launcher, which exists once, in the system loader. Only a Standalone Agent is looked for by the Starter,
because then there may be no Launcher (step 6).

| Situation | Result |
|---|---|
| Standalone Agent of any version attached (`com.jitlogic.zorka.agent.AgentMain` is found) | it wins; nothing is extracted, the Spring Adapter registers nothing |
| the event comes again: second application, child context, DevTools restart, refresh | the running Agent stays. When the `zorka.*` settings differ, one message lists the names that differ, never the values |
| a start failed | not tried again in this JVM |
| `java -jar` and `-javaagent` together | the Launcher keeps the first handle and ignores the second call |

`EmbeddedAgent.start` has a guard of its own, so that no other caller can damage a running Agent. It first looks for the Standalone
Agent as step 6 does (`STANDALONE_PRESENT`), then sets a flag that is never reset, not by a failed start either
(`ALREADY_STARTED`, also while the first start is still running).

**Rejected.** The Spring Adapter together with a Standalone Agent: it would need the Bridge in the Standalone jar and a protocol
between arbitrary versions, for a setup that has a home directory with its own outputs.

### Expected outputs, and when the tracer is on

Classes are woven while they load, before any bean exists. So the tracer's state must be decided at the event, from what can be
known then:

| Output | Expected when | Told by |
|---|---|---|
| `spans` | Micrometer Tracing and Boot's tracing support are on the class path, tracing is not switched off by a property, and the trace mode (tracing design, § 1) is not `spring` | Starter |
| `traces` | Embedded zico is on the class path and switched on | Starter |
| `metrics` | Micrometer and Boot's metrics support are on the class path, and the metrics design's switch (its § 1) is not off | Starter |
| external zico | `tracer.net` is on, by a URL or explicitly | Agent |
| Zabbix traces, Zipkin | `tracer.zabbix`, `tracer.output.zipkin` | Agent |
| tuner | `tracer.tuner.dir` is set and `tracer.tuner` is not `false` | Agent |

| `zorka.tracer` | An output of traces is expected | Tracer |
|---|---|---|
| not set | yes | on |
| not set | no | off |
| `true` | yes | on |
| `true` | no | off, with a message that names the possible outputs |
| `false` | either | off; a tuner directory gives the warning of `ZTX-TOOLS` |

- `spans` as the only output makes a tracer that instruments only trace points (`spring-embed-tracing.md`, point 12). The Agent
  has all it needs in this table before `TracerModule` runs.
- **Zipkin** (`tracer.output.zipkin`) is off while a service `spans` is registered, with the state `ACTIVE` or `IDS_ONLY`, so in
  all three trace modes, with one warning (`spring-embed-tracing.md`, point 15). The registration comes only after the start, so
  at the start the output is expected as the table says.
- An external zico counts with `tracer.net.protocol` = `cbor`, Zipkin with `tracer.output.zipkin.format` = `json`: other values give
  no output. `metrics` and `tracer.distributed` are no outputs of traces.
- `EmbeddedConfig` writes the decision as `tracer` into the finished configuration, before the `AgentInstance` exists: Async Spans
  and the flush at exit read the key before, or without, any Module. An unreadable `zorka.tracer` is dropped and counts as not set.
- `metrics` starts the Module `metrics` and the JVM metrics without a native output. `zorka.metrics=false` wins; the metrics of
  other Modules are counted all the same.
- The expected outputs are no Agent keys. `EmbeddedConfig` puts the set of the request into a field of `AgentConfig`, empty in the
  Standalone Agent, and `InitModule`, `MetricsModule` and the decision above ask it. So a user can neither set nor hide one, and the
  user's key `metrics` (`zorka.metrics`) keeps its own meaning. Unknown names are ignored.
- Two more such fields: `ownPaths` of the request, which `HttpModule` adds to the excludes of its one matcher, so that Span,
  `http.server.request.duration` and `http.server.active_requests` are left out together; and the fixed exclusion
  `100:com.jitlogic.zico.**` of the tracer, which wins over a `tracer.include` with the default priority.

**An expected output that never comes** (a tracing library that turns out to be a no-op, a failing bean): at
`ApplicationReadyEvent` the Adapter calls `ready` with the services it has registered. `spans` in state `IDS_ONLY` is not an
output, nor is Zipkin while `spans` is registered. When no output of traces is left, the tracer **stops recording for the rest of
the JVM**, with one message. Woven classes stay as they are. `LTracer` gets a flag that `TraceHandler.enable()` and the places
that begin or resume a Span read. These run inside a Probe anyway, so `traceEnter` and `traceReturn` get no new check. If
`ApplicationReadyEvent` never comes, nothing is stopped; all queues are bounded.

Requests may already run at that moment. So with the flag set:

- `enable()` leaves the handler disabled **and empties it**: an open trace is dropped like one that was too short (its group closed,
  counted in `TracesDropped`), a detached Span is abandoned. Otherwise up to `tracer.max.trace.records` records would stay on the
  thread for its lifetime, because a disabled handler never pops them;
- a new handler starts disabled;
- a thread that has a handler and never again runs a Spy Probe goes on as outside a Span today: no Span can begin there, and
  one record is used again and again. That costs time and no memory.

`tracer.distributed` is not an output. Without a receiver of traces the tracer is off, and the Agent then writes no trace headers
either.

**Rejected.** Always starting the tracer and dropping its records: full cost for nothing in every application without tracing.
Weaving again when a bean registers: a second pass over all loaded classes, now thousands.

### Life cycle

| Event | What happens |
|---|---|
| context closes, or fails to start | the Adapter removes its services; the Agent goes on |
| context starts again (DevTools, tests) | the Adapter registers again; own classes in the new loader are woven while they load |
| DevTools | run (E3, 4.2.1): one event per restart, on `restartedMain`; the Starter's jar stays in the application loader, the main class comes from a new restart loader each time. So statics of the Starter survive a restart and must not hold a context |
| several contexts | § 3, Registration |
| JVM exit | `AgentInstance` drains the trace outputs for at most 2 s as today, the in-memory one last, and does not wait for the in-memory one once its consumer is gone (§ 3). Spring closes its contexts in its own hook at the same time; what Embedded zico misses then is lost with the process |

### Messages

All lines go to `System.out` in the format of `ConsoleTrapper`: `2026-12-25 15:00:00 WARN zorka <text>`. The Runtime prints them with a
`ConsoleTrapper` of its own, not through a logger. The Launcher has its own few lines of code for the format, as it runs without the
Runtime; the Starter uses them too (§ 2, One copy of everything). The direct prints of `AgentMain` stay; `JdkModuleOpener` prints to
a sink, which the embedded entry connects to the log at `DEBUG`.

Each message appears once per JVM. "WARN" and "ERROR" ones are not affected by `zorka.log`. The messages about settings are
those of `KeyMapping`: finished lines without time and level, those of properties first, then those of environment variables,
each in the order of the names.

| Case | Level | Printed by | Text |
|---|---|---|---|
| started | INFO, always shown | Runtime | `Zorka 3.0.0 started in 430 ms. Traces to: zico http://zico:8640. Metrics to: Micrometer.` (or `none`), see below |
| agent not in this JVM | WARN | Starter | `zorka is switched on, but the agent is not in this JVM. Build the jar with the Zorka plugin and start it with "java -jar", or add -javaagent:<path>/zorka-spring-agent-3.0.0.jar. The application runs without Zorka.` |
| exploded jar | WARN | Starter | `zorka is switched on, but the agent is not in this JVM. Add -javaagent:BOOT-INF/lib/zorka-spring-launcher-3.0.0.jar to the java command. The application runs without Zorka.` |
| no instrumentation module | WARN | Starter | `zorka is switched on, but this Java runtime has no module java.instrument. Add it to the runtime image (jlink --add-modules java.instrument). The application runs without Zorka.` |
| directory not writable | WARN | Launcher | `Zorka cannot write its runtime to /tmp (AccessDeniedException). Set zorka.adapter.runtime.dir to a writable directory. The application runs without Zorka.` |
| Runtime missing or damaged | ERROR | Launcher, also when `EmbeddedAgent` cannot be loaded or called | `The Zorka runtime in this application is missing or damaged. Build the application again with the Zorka plugin. The application runs without Zorka.` |
| start failed | ERROR | Runtime | `Zorka did not start: <exception>. The application runs without Zorka.` and the stack trace |
| Standalone Agent present | INFO, always shown | Starter | `A Zorka agent is already attached with -javaagent. It keeps its own configuration; the embedded agent and its Spring integration stay off.` |
| versions differ | WARN | Starter | `The Zorka starter (3.1.0) and the packaged runtime (3.0.0) do not fit together. Metrics and traces do not reach Spring. Use one version for plugin and starter.` |
| other settings later | WARN | Launcher | `Zorka is already running in this JVM. These settings differ and are ignored: zorka.log, zorka.tracer. Changes need a restart of the JVM.` |
| `zorka` and `zorka.enabled` differ in one source | WARN | Starter | `zorka=true and zorka.enabled=false contradict each other in <source>. zorka.enabled wins.` |
| `zorka.tracer=true` without an output | WARN | Runtime | `zorka.tracer is true, but nothing receives traces. Add Micrometer Tracing, zorka-spring-zico or zorka.tracer.net.http.url.` |
| invalid pattern in `ownPaths` | WARN | Runtime | `The path pattern ~/zico/( of the application's own pages is not valid and is ignored.` (not counted in `ConfigErrors`: it is not the user's) |
| expected output never came | WARN | Runtime, at `ready` | `Micrometer Tracing is present but not active, and nothing else receives traces. Zorka stops tracing.` |
| Agent form of a placeholder | WARN | Starter | `zorka.hostname uses ${$HOSTNAME}, which only the standalone agent understands. Write ${HOSTNAME}. The setting is ignored.` |
| unresolvable placeholder | WARN | Starter | `zorka.hostname refers to ${NAME}, which is not defined. The setting is ignored.` |
| Standalone settings, also for `zorka.agent.jar` | WARN | Runtime | `zorka.home.dir is a setting of the standalone agent and is ignored.` |
| `zorka.include` | WARN | Runtime | `zorka.include is not supported here. Use spring.config.import.` |
| invalid log level | WARN | Runtime | `zorka.log.com.example has no valid log level: LOUD. Use TRACE, DEBUG, INFO, WARN or ERROR. The setting is ignored.` (an empty value shows as `(empty)`) |
| unreadable boolean, for `zorka.tracer` or a key with an embedded default | WARN | Runtime | `zorka.zabbix has no valid value: maybe. Use true or false. The setting is ignored.` (an empty value shows as `(empty)`) |
| unreadable number, for a key with an embedded default | WARN | Runtime | `zorka.tracer.min.trace.time has no valid value: abc. Use a whole number. The setting is ignored.` (an empty value shows as `(empty)`) |
| Streaming Tracer | WARN | Runtime | `zorka.tracer.type=streaming is not supported here, because zico does not support it yet. The setting is ignored.` |

The start line names, in this order: for traces the outputs that `TracerModule` has created (`zico <url>`,
`Zabbix <address>`, `Zipkin <url>`), then, while the tracer is on, `Micrometer Tracing` (`spans`), `Embedded zico` (`traces`) and
`tuner <directory>`; for metrics the outputs that `MetricsModule` has created (`InfluxDB <url>`, `OpenTSDB <url>`,
`Graphite <address>`, `Prometheus push gateway <url>`, `Prometheus`), then `Micrometer` (`metrics`), also with `zorka.metrics=false`.
An output of the Agent's own is named only when it was created. The expected ones (`Micrometer Tracing`, `Embedded zico`,
`Micrometer`) and the tuner are named without asking whether the two Modules exist: a Module Trigger may create `tracer` later
(`zorka.modules` without `init`), and Probes count without `metrics`, also when it has failed (a refused InfluxDB URL). They are left
out in one case, when the Module `tracer` has failed (a refused zico URL): most Modules with Probes, and `metrics`, require it and
fail too, so the line says `none` after the `ERROR` lines, although a few that do not require it, such as `logging`, still count
then. The line shows the moment of the start: it does not name an output that a Module Trigger creates later, nor see a later failure.
URLs appear as the HTTP client reads them (scheme, host, port, path), without query and fragment, and without a path that has an `@`.
The client refuses a URL with user info, so such an output does not run and is not named.

Run: the application starts normally with an unwritable temporary directory as far as Zorka is concerned (Tomcat then fails on its
own), and with a `java.instrument` module missing (`--limit-modules`, JDK 17, 21, 25: the JVM skips the Launcher silently). With
`-javaagent` on a runtime image without that module the JVM itself refuses to start (run, `jlink` 21); that is not in Zorka's
hands.

**Changes in** `AgentMain`, `JdkModuleOpener`, `RealSpyRetransformer` (blocks, through `ClassRetransformer`), `ModuleManager` (replay
of Triggers without the reload), `SpyClassTransformer` (original files), `LTracer`, `TraceHandler` and `LTraceHandler` (stop flag),
`AgentConfig`, `InitModule`, `MetricsModule`, `TracerModule` (expected outputs).

## 6. Packaging

### Artifacts

All have the group `com.jitlogic.zorka` and the version of the repository. Names fit for publishing, which is not part of this
Epic: `./mvnw install` and Gradle's `publishToMavenLocal` put them into the local repository.

| Directory | Artifact | Java | Content |
|---|---|---|---|
| `agent/zorka-embedded` | `zorka-embedded` | 8 | the Runtime |
| `spring/zorka-spring-launcher` | `zorka-spring-launcher` | 17 | Launcher; its manifest has `Premain-Class` |
| `spring/zorka-spring-boot-starter` | `zorka-spring-boot-starter` | 17 | Starter with the Spring Adapter; depends on the Launcher |
| `spring/zorka-spring-agent` | `zorka-spring-agent` | 17 | the jar for `-javaagent`: Launcher and Runtime |
| `spring/zorka-spring-zico` | `zorka-spring-zico` | 17 | Embedded zico; content in `spring-embed-zico.md` |
| `spring/zorka-spring-packaging` | `zorka-spring-packaging` | 17 | packaging library, no Maven or Gradle API |
| `spring/zorka-maven-plugin` | `zorka-maven-plugin` | 17 | the name gives the goal prefix `zorka` |
| `spring/zorka-gradle-plugin` | plugin id `com.jitlogic.zorka` | 17 | own Gradle build with its own wrapper |

**One starter for Boot 3.5 to 4.2.** It is compiled against 3.5. The two Boot classes the start needs,
`ApplicationEnvironmentPreparedEvent` and `SpringApplication`, are the same in all lines, and the prototype's listener ran
unchanged on 3.5, 4.0, 4.1 and 4.2. Nothing links to `EnvironmentPostProcessorApplicationListener`, which moved to another package
in 4.0. Where lines differ, the Adapter has separate configuration classes with conditions on class names. **Rejected**: a starter
per line: the developer would have to change it with every Boot upgrade.

### The application jar

```
META-INF/MANIFEST.MF                       + Launcher-Agent-Class: com.jitlogic.zorka.spring.launcher.ZorkaLauncher
                                           + Can-Retransform-Classes: true
META-INF/zorka/runtime.jar                 the Runtime, stored, after the .ztx filter
META-INF/zorka/runtime.properties          version, protocol, size, SHA-256
META-INF/services/com.jitlogic.zorka.deps.slf4j.spi.SLF4JServiceProvider
com/jitlogic/zorka/spring/launcher/*.class the Launcher, for java -jar
org/springframework/boot/loader/...        unchanged
BOOT-INF/lib/zorka-spring-launcher-3.0.0.jar   put there by Boot as a dependency of the starter, for extracted jars
BOOT-INF/lib/zorka-spring-boot-starter-3.0.0.jar
BOOT-INF/layers.idx                        + two lines, see below
```

- **The Launcher is there twice.** `java -jar` needs it at the root. `extract` drops classes at the root but keeps the manifest,
  and a JVM whose `Launcher-Agent-Class` is missing does not start. As a dependency of the starter it is in `BOOT-INF/lib`, in
  `classpath.idx` and in every extracted form without any work of the plugins.
- **The Runtime is outside the application's class path.** The Launcher appends it to the bootstrap search only. The prototype
  needed the system search too, for two things. Both are solved and run (E7, 3.5.16 on JDK 17, 4.2.1 on JDK 25; same Probes and
  Spans as before): the Agent's resources come from the open jar (`AgentResources`, § 2), and the Agent's relocated slf4j finds
  its provider through the services file, which is part of the Launcher. Its name is relocated, so the application's slf4j does
  not see it.
- **Layers.** Without an entry in `layers.idx`, `extract --layers --launcher` stops with `No layer defined in index for file …`
  (run, 3.5.16 and 4.2.1). The library adds `com/jitlogic/zorka/spring/launcher/` and `META-INF/zorka/` to the layer that holds
  Boot's loader (`org/`), whatever its name is. So the 2.5 MB of the Runtime lie in a layer that rarely changes, not in the one of
  the application's classes.
- A `Launcher-Agent-Class` of somebody else fails the build with both names. One jar can have only one.

**Rejected.** The Runtime inside the Launcher's library jar: it would survive every form without help, but every form works
without it (next table), the runtime would be on the class path against the Spec, and the `.ztx` filter would have to rebuild a
library.

| Form | Starts Zorka by | Shown |
|---|---|---|
| `java -jar app.jar` | itself | run |
| `extract`, then `java -jar` | itself | run |
| `extract --layers`, then `java -jar` | itself | run |
| `extract --launcher`, `extract --layers --launcher`, then `JarLauncher` by name (usual in images) | `-javaagent:BOOT-INF/lib/zorka-spring-launcher-3.0.0.jar`; that Launcher finds the Runtime in `META-INF/zorka` of the working directory | run |
| `java -cp …`, IDE | `-javaagent:zorka-spring-agent-3.0.0.jar` | run |
| image from `spring-boot:build-image` | not supported: the goal packs the original jar again and does not see the Runtime (read). Add `zorka-spring-agent` to the image and `-javaagent` to `JAVA_TOOL_OPTIONS` | read |
| war | not supported; `-javaagent` as above | – |
| native image | not supported: there is no instrumentation | – |

### Packaging library

One call rewrites a finished Boot jar in place. Steps:

1. check the input: `BOOT-INF/`, `Start-Class`, starter present, no class of the Runtime's packages in a library (§ 2), no foreign
   `Launcher-Agent-Class`, starter and plugin of the same version;
2. prepare the Runtime: **here the `.ztx` filter of `ZTX-TOOLS` runs** and adds `src/main/zorka/*.ztx`; then size and digest;
3. write the new jar to a temporary file: all entries in order, with their compression, time stamps and permissions; changed
   manifest and `layers.idx`; the new entries with the time stamp of the manifest, so that the result is reproducible;
4. check the output: one Runtime, the Launcher at the root, nested jars still stored;
5. replace the input.

A jar that already has `META-INF/zorka/` gets these entries replaced, so the call can be repeated. Both plugins only collect the
inputs and call it. The build of `zorka-spring-agent` calls step 2 as well, so the Runtime is described by the same code there.

**Rejected.** Boot's `LayoutFactory`: it can add classes, but no manifest attributes; the developer would have to declare the
factory inside Boot's plugin; and Gradle has another interface.

### Maven

| Goal | Phase | Does |
|---|---|---|
| `zorka:embed` | `package` | rewrites the artifact of `spring-boot:repackage`, also one with a classifier |
| `zorka:agent` | `initialize` | resolves `zorka-spring-agent`, adds it to `spring-boot.run.agents`, and to `argLine` for Surefire and Failsafe |

- Run with a throwaway plugin on 3.5.16 and 4.2.1 (E8): the goal after `repackage` gives a jar that starts the Agent, and
  `package` runs tests with Zorka's and JaCoCo's agent in the same JVM.
- Maven runs goals of one phase in the order of the plugins in the POM. When `zorka:embed` finds an ordinary jar it fails with
  `Declare zorka-maven-plugin after spring-boot-maven-plugin.` (run).
- `argLine` is a property of the project, extended the way JaCoCo does it, so both work in any order. A POM with its own
  `<argLine>` in Surefire must contain `@{argLine}`, as with JaCoCo.
- `spring-boot.run.agents` must be set as a user property of the **Maven session**. `spring-boot:run` first runs the lifecycle in
  a fork, and a property of the forked project is lost: Boot then attaches nothing (run). A value the user gave is kept and
  extended. An explicit `<agents>` in Boot's plugin hides the property; then the goal warns.

### Gradle

- The plugin reacts to `org.springframework.boot`, adds the starter in the plugin's version, and adds an action at the end of
  `bootJar`. Run with Gradle 8.14.3 on Boot 3.5.16 and 4.2.1: the jar starts the Agent and can be extracted, and the second build
  finds `bootJar` up to date, because an action belongs to its task. The Runtime and the `.ztx` files are declared as inputs of
  the task.
- `bootBuildImage` takes the jar of `bootJar`, so the Runtime is in the image, but the buildpack starts the class: `-javaagent` as
  in the table of forms.
- `bootRun` and `Test` tasks get a `CommandLineArgumentProvider` with `-javaagent`. It adds to the arguments that are already
  there.
- Supported versions: Gradle 8.14 and later 8.x, 9.x. The wrapper of the plugin's own build is a matter for `PACKAGING`.

Both plugins add the agent also when `zorka` is off, so that the property alone switches it on.

### Runtime file

| Question | Choice |
|---|---|
| where | `java.io.tmpdir`, or `zorka.adapter.runtime.dir` |
| one per | process: a new directory `zorka-runtime-<random>` (`Files.createTempDirectory`, `rwx------` on POSIX) with `lock` and `runtime.jar`. `lock` is created and locked **first**, before the Runtime is written, and stays locked until the JVM ends |
| check | size and SHA-256 while writing, against `runtime.properties` |
| while off | nothing is written |
| cleanup | a shutdown hook deletes the directory. On Windows the open jar cannot be deleted, and a killed JVM deletes nothing, so each start removes leftovers: directories `zorka-runtime-*` of the same owner that have a `lock` file, are older than one minute, and whose `lock` it can lock. A running JVM holds that lock; the minute protects one that has not locked yet. A directory without `lock` is never touched: it may belong to somebody else, or its JVM was killed before it wrote more than an empty directory |

**Reason.** A digest computed at build time notices damage; the owner-only directory keeps other users from exchanging the file
between writing and opening. **Rejected.** One shared file per version: saves 30 ms and 2.5 MB of temporary space, and brings
races, trust in a file somebody else wrote, and no safe moment to delete it. Not proven: cleanup with locks in containers that
share a temporary directory (tests in `PACKAGING`: two JVMs and a killed one; and, as a unit test, directories without `lock`, with a
free `lock` but younger than a minute, and older).

### Signing

The jar is signed **after** `zorka:embed` or `bootJar`. Run: `jarsigner -verify` accepts a rewritten jar that was signed
afterwards; a jar signed before is broken by the rewriting, as by any change of its manifest. The library refuses an input with
signature files in `META-INF`.

### CDS and AOT cache

Run on JDK 25 with Boot 4.2.1, time to the first response, third of three rounds:

| ms | plain | CDS archive | AOT cache |
|---|---|---|---|
| Zorka packed, switched off; cache trained that way | 1335 | 1117 | 957 |
| Zorka on; cache trained with Zorka on | 3769 | 2863 | 2805 |
| Zorka on; cache trained with Zorka off | 3769 | 3016 | 2552 |

- Packed but off, Zorka does not disturb either cache.
- With Zorka on both still work, but less: the JVM shares only classes of the bootstrap loader once something was appended to its
  search, and leaves out classes an agent has changed. It says so with the warning `Sharing is only supported for boot loader
  classes because bootstrap classpath has been appended`, twice. That cannot be avoided; `-XX:-PrintWarnings` hides it (run).
- These are single runs on a shared host with the prototype's logging, good for "works or not". They are no measurement of the
  start-up cost; that is for `PERF`.

### Sizes

| Part | Now | Budget |
|---|---|---|
| Runtime, before the `.ztx` filter | 2.48 MB (2026-12-26; `zorka.jar` the same) | 2.6 MB |
| Launcher at the root and as a library | 0.006 MB each (prototype) | 2 × 0.03 MB |
| Starter with Spring Adapter | – | 0.25 MB |
| **Sum** | | **2.91 MB**, below the limit of 3 MB |

Embedded zico has its own limit. The library prints the added size; a test in `PACKAGING` compares it with the budget.

## 7. Work that follows

### Changes in the Agent

| Class | Change | Why it cannot be avoided | Standalone Agent |
|---|---|---|---|
| `AgentMain`, `JdkModuleOpener` | rest goes to `AgentInstaller`; sink for prints | second entry | same order, same prints |
| `AgentConfig`, `ZorkaConfig` | layers, no home directory, log file in `zorka.log.dir` (embedded only), literal values, names in messages; legacy parts out | configuration from Spring | has one layer and a home directory: same results |
| `ZorkaConfig`, `ZtxMatcherSet` | resources through `AgentResources` | Runtime off the class path | default source is the class, as today |
| `ModuleManager` | replay of Triggers as a method of its own, `replayTriggers` | existed only inside `reload()` | `reload()` calls it |
| `RealSpyRetransformer` | selecting and retransforming move to `ClassRetransformer`; blocks for the rest of the pass | one class per 100 ms is too slow; the pass needs the same code | requests as today: blocks of one class, 100 ms |
| `SpyClassTransformer` | original class files for early classes | annotations are missing in the JVM's bytes | no early classes, no change |
| `LTraceHandler`, `LTracer`, `TraceGroupRules`, `AsyncTable`, `HandOff` and the processors of tracing § 11 | read the `SpanConsumer` slot; quiet thread | tracing payloads | one volatile read per Span and place. Hot path: `AGENT-CORE` shows the cost |
| `LTracer`, `TraceHandler`, `LTraceHandler` | stop flag; empties the handler | expected output that never comes | never set |
| `AgentConfig` | set of expected outputs, own paths, fixed exclusions of the tracer (`setEmbedded`, once); no properties | tracer and metrics are decided before a bean exists | empty |
| `ZicoHttpOutput`, `LTraceHttpOutput`, `STraceHttpOutput` | the first two renamed `ZicoOutput` and `LTraceOutput`, as they no longer always use HTTP; sending, its answers and its log lines go to `TraceTransport` and `HttpTraceTransport`, whose answer replaces `CborResendException`; ids shared when told to | the same bytes and rules in memory, without a copy | same bytes, ids, requests, retries, "unsent" marks and messages (only the class names in the log lines follow) |
| `TraceMarker` | "unsent" per output (`EXTERNAL`, `EMBEDDED`), set under the marker's lock; ids for encoders, in one object that is null until used | two outputs to zico | one output to zico: "unsent" as today, the ids are never set |
| `ZorkaAsyncThread` | survives an `Error`, from an item, `flush` or the cycle (§ 3, Failures); `LTraceOutput` and `STraceHttpOutput` then start a new session | an `Error` of a consumer must not end the output | **improves**: the output survives there too |
| `ZorkaAsyncThread` | for an output that may wait (`mayWait`): takes an item only when one is there and data can be taken (`canTake`); `drain` and a submit to a full queue ask for the latter too | records that wait for a consumer must not hold up the exit | no output may wait: takes items as today, `canTake` is never asked |
| `DaemonThreadFactory` and all other places that construct an `AgentThread` (§ 3, Removal and leaks) | through `AgentThreadFactory` | leaks of application loaders | constructs directly, as today |
| `MBeanServerRegistry` | deferred registrations are safe for several threads; the MBean server is called without a lock | during a late start a Module Trigger on an application thread registers attributes beside the start, which could fail with an exception | same results; the race is gone there too |
| `MetricCollector`, `TaskScheduler`, `AgentInstance` | the collector calls `MetricSubscriptions` after `rollInterval` and before the export, and schedules one single run for them (`TaskScheduler.scheduleOnce`) when the last metric goes; `AgentInstance` builds them with the store | a subscriber gets changes after each cycle, and the last removals, which no cycle would see | nobody can subscribe: a cycle reads one empty list more, nothing more is scheduled |
| `StoredMetric`, `CallCell`, `CounterCell`, `MetricsModule`, `InitModule` | rows of the real series; metrics without a native output | `spring-embed-metrics.md` § 8 | no subscriber: same |
| `TracerModule` | conditions of its outputs in `TraceOutputs`, names of its outputs; trace points only, in-memory output | on only with an output | reads the same keys as today |
| `HttpModule`, `TracerModule` | further fixed exclusions from the embedded entry | own pages and classes of Embedded zico, whatever the application configures | none are added |
| `AgentDiagnostics` | counter `BridgeErrors`; `EmbeddedTracesDropped` comes with the service `traces` | failures and losses must be visible, and not counted as those of the external zico | one more attribute for each, always 0 |

### Tests

| In | What |
|---|---|
| `AGENT-CORE`, unit | mapping of all examples; closed list complete, no key or Probe Group in the reserved prefix; defaults open no port and write no file; Bridge: late registration, order, removal, failures, waiting consumers; the first record after a removal reaches the next consumer; the output gives the same bytes with both transports; two outputs to zico write the same ids, and with one output to zico and Zipkin no Span gets a context; `drain` with records waiting and no consumer returns at once, and the external output gets its time; a full in-memory queue leaves `TracesDropped` and the result of `submit` alone; `false`, an exception, a removal before and during a call: number of attempts, messages, counters and "unsent" mark for each; over HTTP the same for 401 (first, second, after the client's own resend), 412, 500, 502 and no connection; `ZorkaAsyncThread` after an `Error` |
| `AGENT-CORE`, forked JVM with a test launcher | start with loaded classes, annotated method in a loaded class and after a second retransformation, budget with 200 generated classes, Triggers replayed, transformer registered before the Modules, requests of other threads during the pass and tuner requests after it are carried out, order of the pass, stop flag with a trace open, no Agent thread with the application's loader, a Module Trigger on another thread during the start whose Module creates a thread, loader collected after removal and restart |
| `AGENT-CORE`, e2e | the existing suites unchanged: the Standalone Agent is the same |
| `PACKAGING`, unit | library: every check, repeated call, layers, foreign attribute, size; Launcher: line format, services file, cleanup rules; Starter on 3.5: reading, switch, Kubernetes variables, messages (Standalone Agent without a Launcher too), bootstrap context, contexts and restarts |
| `PACKAGING`, e2e suite `embedded` | all forms of the table on 3.5, 4.0, 4.1, 4.2 with Maven and Gradle; `spring-boot:run`, `bootRun`, tests with JaCoCo; signing; Standalone Agent beside it; two JVMs and a killed one with one temporary directory |

### Proposed parts

`AGENT-CORE`, in this order; each leaves the Standalone Agent working:

1. module split, `AgentInstaller`, `AgentResources`, shared build settings and jar tests
2. legacy removals
3. embedded configuration and mapping
4. entry, guard, messages, thread factory
5. `ClassRetransformer`, loaded classes and original files
6. expected outputs, stop flag, metrics without native outputs
7. Bridge with `metrics`, `ready`
8. slots `spans` and `span-control` with fixture payloads
9. transport separated from the output, `traces`, two outputs
10. regression and sizes

Parts 7 to 9 need only part 4 and can run side by side. `PACKAGING` keeps the parts of its Spec: Launcher, Starter, library, Maven
plugin, Gradle plugin, suite for each build.

### Limits for the guide

- The first part of the start-up is not in the traces: everything before `ApplicationEnvironmentPreparedEvent`.
- Library classes loaded before the start are missing in Call Trees unless a Probe needs them; annotations in such libraries have
  no effect.
- Settings are read once per JVM; a DevTools restart does not apply changed ones.
- Only names as the Agent spells them; no relaxed binding.
- Images from `spring-boot:build-image`, exploded jars, IDE runs and wars need `-javaagent`; native images are not possible.
- Checkpoint and restore (CRaC) was not looked at.
- With a central zico `zorka.tracer.min.trace.time` should be greater than 0. The same value then holds for Micrometer Tracing: short
  requests are missing in the tracing backend too, and spans of the application's own in them lose their parent
  (`spring-embed-tracing.md`, § 14). To reduce only what the tracing backend gets, use Spring's sampling.
- With Zorka on, CDS and AOT caches save less, and the JVM prints a warning about sharing.

## Choices the user accepted

Accepted on 2026-12-25, with the remark that code must not be duplicated much (§ 2, One copy of everything). They change what a
developer sees or could reasonably be different. The table includes the changes of Round 2, which the user accepted on the same day.
Each choice has its reason in the section named.

| # | Choice | Why | § |
|---|---|---|---|
| 1 | Keys of the Spring Adapter begin with `zorka.adapter.` | no Agent key begins like that; `zorka.spring.`, `zorka.metrics.` and `zorka.tracer.` are taken | 4 |
| 2 | `tracer.min.trace.time` is 0, not 1000 ms. A higher value also keeps short requests out of the tracing backend | otherwise a developer sees no ordinary request; an external zico gets every request unless the value is set | 4 |
| 3 | The tracer is decided at the start from the outputs that are expected, and stops for good when none of them appears; traces open at that moment are dropped | classes are woven while they load; a tracer without a receiver only costs | 5 |
| 4 | `zorka.tracer=true` without any output leaves the tracer off, with a message | same reason; the Standalone Agent would send to `127.0.0.1:8640` | 5 |
| 5 | Of the classes loaded before the start, only those with Probes and the application's own are instrumented | the other 1000 cost up to a second and are Spring's start-up code | 5 |
| 6 | At most 500 ms for that pass: classes with Probes first, then the main class, then the other own classes; the rest continues in the background; goal for the whole start: 1 s | measured with 200 own classes: 160 to 305 ms, whole start 0.4 to 1.0 s | 5 |
| 7 | Messages of the Agent from `WARN`, plus one line about the start | `INFO` gives about 1000 lines per start | 4, 5 |
| 8 | A Standalone Agent in the same JVM wins and the Spring Adapter stays off | no protocol between arbitrary versions | 5 |
| 9 | Extensions only with an explicit `zorka.ext.dir`; `zorka.include` refused | no home directory; Spring has `spring.config.import` | 4 |
| 10 | The service name in zico is `spring.application.name` | it is the name Spring users already set | 4 |
| 11 | Sizes: Runtime 2.6 MB, Launcher 2 × 0.03 MB, Starter 0.25 MB | 2.91 MB of 3 MB; little is left for growth | 6 |
| 12 | Images from `spring-boot:build-image` need `-javaagent` | the goal packs the jar again without the Runtime | 6 |
| 13 | At most 256 traces wait for Embedded zico before its bean exists. They do not delay the JVM's exit, and lost ones are counted separately | the start-up trace is kept, the memory is bounded | 3 |
| 14 | One small change of the Standalone Agent: an output thread survives an `Error`. Two more diagnostic counters stay 0 there | today the output is dead until the JVM restarts | 3, 7 |

## Changes since the user's acceptance (Round 2)

History. The review of Round 1 led to these changes of what was accepted. The user accepted them on 2026-12-25.

| # | Accepted | Now | Why | § |
|---|---|---|---|---|
| 1 | Choice 2: the minimum trace time concerns zico; "no meaning" for Micrometer Tracing | the default stays 0; a higher value also keeps short requests out of the tracing backend | the user's decision in the tracing design | 4 |
| 2 | Choice 3: the tracer stops for good when no output appears | the same, and traces open at that moment are dropped at once | they would stay in the memory of their threads | 5 |
| 3 | Choice 6: the order of the classes in the 500 ms was not named | classes with Probes first, then the main class, then the other own classes | otherwise chance decides what is done in time | 5 |
| 4 | Choice 13: at most 256 traces wait for Embedded zico | the same number; waiting traces do not delay the JVM's exit, and lost ones are counted separately (`EmbeddedTracesDropped`) | up to 2 s longer exit; losses were counted against the external zico | 3 |
| 5 | Choice 14: one small change of the Standalone Agent | still the only change of its behavior. Named in addition: two more diagnostic counters, always 0. Taken back: ids given to every Span when there are two outputs, which would have sent more Spans to Zipkin | the Standalone Agent must not change | 3, 7 |
| 6 | § 2: a new output class beside the existing ones, two classes that only build it, an encoder class | today's two classes stay the only copy, renamed `ZicoOutput` and `LTraceOutput`; only the sending (HTTP or Bridge) is exchanged | the user's remark on duplicates | 2 |
| 7 | § 2: list of what exists twice | one entry more, the one-line services file of slf4j, with a test that compares both | it was missing in the list | 2 |
| 8 | § 3: all operations of `spans` written out; Modules read the consumer slot | a rule for the types, the operations only in the tracing design; the Modules do not change | two copies had already drifted apart; Modules may not use `zorka-core` | 3 |
| 9 | § 3: Embedded zico asks for a new session by an exception | it answers `false`; an exception is a failure | a normal restart printed a stack trace | 3 |
| 10 | § 5: a collecting retransformer is replaced after the pass | one object stays and changes its behavior | four classes hold it; late requests would be lost | 5 |
| 11 | § 5: the Launcher looks for a Standalone Agent | the Starter does, first of all | without a Launcher the advice was to add a second Agent | 5 |
| 12 | § 6: directory `zorka-<random>`, cleanup by lock only | `zorka-runtime-<random>`, locked before it is filled; cleanup only with a `lock` file and after one minute | a JVM that is just starting could lose its directory | 6 |

Only made precise, without another decision: the expected outputs are no Agent keys (§ 5), all Agent threads go through one factory
(§ 3), example 16 of the key mapping uses a settled key (§ 4).

## Changes since the user's acceptance (Round 3)

The review of Round 2 changed **no accepted decision**. Only made precise:

- the answers of the transport: two values, and the new result "gone" (§ 2, Seams);
- an exception of the service `traces` counts as "may be stored" until the zico design promises all or nothing (§ 2, Seams);
- the output's thread takes a record only when a consumer can get it (§ 3, Registration, late and repeated);
- the "unsent" mark is set under the marker's lock (§ 3);
- a second thread constructs the Agent's threads during and after the start (§ 3, Removal and leaks);
- the service `probe-groups` is gone, as the accepted metrics design has no modes (§ 3, Services).
