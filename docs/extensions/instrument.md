---
layout: docs
title: "Instrumentation"
short: "Instrument"
comment: "Spy definitions, matchers, processors and the tracer"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 30
---

A Module instruments application methods with the Spy DSL: `ctx.spy()` returns a `Spy`, which builds
`SpyDefinition`s from `SpyMatcher`s, `SpyProbe`s and `SpyProcessor`s, and `ctx.tracer()` returns a `Tracer`, whose
processors start traces and attach attributes to them. This page describes these types: `Spy`, `SpyDefinition`,
`SpyMatcher`, `SpyProbe`, `SpyProcessor`, `SpyDefArg`, `AnnotationHandler` with `AnnotatedMethod` and `AnnotationData`,
and `Tracer`. A typical use, inside a Module constructor:

```java
Spy spy = ctx.spy();
SpyProcessor noop = rec -> rec;
spy.add(spy.instrument("MY_HANDLER")
    .include(spy.byMethod("com.example.Handler", "handle"))
    .onEnter(spy.fetchArg("REQ", 1), noop));
```

## How the Spy works

The agent inserts probes into instrumented methods at three points: method entry, normal return and exit with an
exception. A probe fetches a value (an argument, the return value, the exception) into a record, a
`Map<String, Object>`. The record is passed through the chain of processors of that stage, and when the method has
finished, through the chain of the submit stage. The stages are the constants `Spy.ON_ENTER`, `Spy.ON_RETURN`,
`Spy.ON_ERROR` and `Spy.ON_SUBMIT`.

* All processing runs on the application thread that called the method, so a processor must be thread safe and
  fast.

* A processor that returns `null` drops the record: the rest of the chain does not run.

* The Policy Check and the processor guard are described in [Policy Check and Protections](policy.md). In short, an
  exception thrown by a processor of an Extension never reaches the application: the guard catches it, counts it and
  the record goes on unchanged.

## SpyDefinition

`SpyDefinition` describes one instrumentation. `spy.instrument(name)` creates an empty one, `getName()` returns the
name (shown in diagnostics), and the other methods configure it:

* `include(matchers...)` selects the classes and methods to instrument; a method matching any of the matchers is
  instrumented;

* `onEnter(args...)`, `onReturn(args...)`, `onError(args...)` and `onSubmit(args...)` declare what is fetched and
  processed at each stage, in the given order. The arguments are probes and processors; at the submit stage the
  record already holds everything fetched by the other stages, so use processors there.

A definition is immutable: every configuring method returns a new definition and leaves the receiver unchanged.
Keep the result of the last call, as the chained style does. A definition instruments nothing until it is
registered with `spy.add(definitions...)`, or returned by an annotation handler (see Instrumenting by annotation values).

`spy.instrument(name)` measures the time of each call (record fields `T1`, `T2` and `T`). `spy.instance(name)`, new in
API 1.2, creates a definition without any probes or processors: use it when you don't need the time. Applied as it is,
it makes a method a trace point: the method is traced, and nothing else happens.

When you fetch the object an instrumented method belongs to (`this`) in a constructor, do it on return: at entry the
object does not exist yet. The agent refuses to fetch `this` at the entry of a constructor: it stores `null` and logs
a warning.

## SpyMatcher

A `SpyMatcher` selects classes and methods. It has no methods of its own; you create matchers with `Spy` and pass
them to `SpyDefinition.include`.

* `spy.byMethod(classPattern, methodPattern)` matches public methods whose class and method names match the patterns.

* `spy.byMethod(access, classPattern, methodPattern, retType, argTypes...)` also selects by access flags, return type
  and argument types.

* `spy.byInterfaceAndMethod(...)` in the same two forms matches the methods of classes that implement an interface
  whose name matches the first pattern; only interfaces the class declares itself are matched (see `byAnyInterfaceAndMethod`
  for the whole hierarchy). It matches every method of the
  class that fits the method pattern, not only the methods of the interface, so a marker interface works.

* `spy.bySuperclassAndMethod(superclassPattern, methodPattern)` matches the public methods declared in a class that
  has a superclass, at any level, whose name matches the first pattern (`java.lang.Object` does not count). The long
  form `bySuperclassAndMethod(access, superclassPattern, methodPattern, retType, argTypes...)` selects by access flags,
  return type and argument types, as `byMethod` does.

* `spy.byAnyInterfaceAndMethod(...)` in the same two forms matches the public methods declared in a class that has
  an interface whose name matches the first pattern, whether the class declares it itself, inherits it from any
  superclass or reaches it through any super-interface.

* `spy.byClassAnnotation(annotation, methodPattern)` matches the public methods whose name matches the method pattern
  in classes that carry the annotation.

* `spy.byMethodAnnotation(classPattern, annotation)` matches the methods that carry the annotation in classes whose
  name matches the class pattern. It takes methods of any access (public, protected, package and private), but no
  constructors and no static initialisers.

### Direct and transitive matching

* Every matcher selects the methods declared in the class being instrumented. The methods of the superclass or
  interface you name are not matched: use `byMethod` for them.

* Direct or transitive is a property of the matcher. `byInterfaceAndMethod` looks only at the interfaces the class
  declares itself; `bySuperclassAndMethod` and `byAnyInterfaceAndMethod` look at the whole hierarchy. A transitive
  matcher in one definition does not widen a direct matcher in another definition that applies to the same class.

* The hierarchy is read from the class files of the supertypes, through the resources of the class loader of the
  instrumented class. A supertype whose class file cannot be found (a generated class, for example) ends its branch:
  the agent writes a debug line and counts it in the statistic `CrvBytecodeMisses`, and everything else still matches.

### Annotations

* The annotation is named as a class (`org.springframework.stereotype.Controller`) or with a mask (`*`, `**`);
  regular expressions with `~` are not accepted. The agent compares the descriptor `Lname;` that the class file holds.

* Only annotations recorded in the class file of the class or method itself count, with runtime and class retention.
  Annotations are not inherited from superclasses and meta-annotations are not followed, so register
  `@RestController` and `@Controller` as two matchers.

### Matching loads no class

Matching never loads a class and never asks the class loader for a loaded one: the hierarchy and the annotations
come from class files, so instrumenting a class does not change the order in which the application loads its classes.
This holds for retransformation too: the agent selects the loaded classes to retransform from names and from
annotations it reads from class files, never through `Class.getAnnotations()`.

### Name patterns

A class or method pattern is one of:

* an exact name, where `.` is a dot and `$` a dollar sign: `org.apache.catalina.core.StandardHostValve`;

* a mask: `*` stands for one or more letters, digits or underscores (it does not cross a dot, so `org.jboss.*` matches
  the classes of one package), and `**` for any text including dots (`org.jboss.**` matches the classes of the package
  and of its sub-packages). A pattern always matches the whole name;

* a regular expression, when the pattern starts with `~`: `~.*Servlet`;

* `null`, which matches every name.

### Access flags, return types and argument types

* `access` is 0 for any access or a combination of `Spy.AC_PUBLIC` and `Spy.AC_PROTECTED`, added with `|`: a method
  matches when it has at least one of the flags. The short form of `byMethod` selects public methods.

* `retType` and each argument type are written as in Java: `void`, `int`, `boolean`, `String` (the classes of
  `java.lang` may be written without the package), `java.util.Map`, `byte[]`. `null` as the return type means any
  type. Nested classes are written with `$`: `okhttp3.Interceptor$Chain` (the dotted form matches nothing).

* Without argument types the matcher accepts any arguments. Listed argument types must match the first arguments of
  the method, and further arguments are allowed; to say that there are no more arguments, end the list with
  `Spy.SM_NOARGS`. `SM_NOARGS` alone matches a method without arguments.

### Instrumenting by annotation values

`byClassAnnotation` and `byMethodAnnotation` only tell that an annotation is there. When the instrumentation depends on
the values of annotations, or on annotations of parameters, use `spy.onAnnotations(annotationPackage, handler)`, new in
API 1.2 as are its types. The `AnnotationHandler` gets the methods of each class that has annotations of the package,
and returns the definitions for each of them:

```java
Spy spy = ctx.spy();
spy.onAnnotations("com.example.audit", method -> {
    List<SpyDefinition> definitions = new ArrayList<>();
    for (AnnotationData a : method.annotations()) {
        if (a.type().equals("com.example.audit.Audited")) {
            definitions.add(spy.instance("AUDIT")
                .onEnter(spy.put("ACTION", a.values().get("action")), auditProcessor));
        }
    }
    return definitions;
});
```

* A class counts when it, one of its methods or one of their parameters has an annotation of the package, or of a
  package below it, with runtime or class retention. The handler then gets every method of the class that has a body, one
  call per method. Constructors, static initialisers and methods generated by the compiler (bridge, synthetic) are left
  out. Other classes are not touched.

* `AnnotatedMethod` describes the method: `className()`, `methodName()`, `descriptor()`, `access()`,
  `classAnnotations()`, `annotations()`, `parameterAnnotations(i)` and `parameterName(i)`. Parameters are counted from 0
  in the order of the descriptor, so in an instance method parameter `i` is fetched with `fetchArg(dst, i + 1)`. The
  name of a parameter is null when the class was compiled with neither `-parameters` nor `-g`.

* `AnnotationData` has the class name of the annotation (`type()`) and its `values()`. Only values written in the source
  are there: the default of a member is not in the class file of the annotated class. An enum constant is its name and a
  class its class name, as `String`; a nested annotation is an `AnnotationData` and an array a `List`.

* The returned definitions apply to exactly that method, one overload and not the others, after those registered with
  `spy.add`. They must have no matchers. An empty list leaves the method alone.

* The handler runs while the class is loaded, on the thread that loads it, and on several threads at once. Don't load
  application classes in it. When it throws, the error counts for the Module and is logged once for the class, and the
  class gets none of its definitions; other instrumentation of the class still works.

* The registration ends when the Module stops. It retransforms nothing: a class loaded before the registration, also
  before a reload of the agent, gets no definitions unless something else retransforms it. So register in a Module that is
  created at start, not by a Module Trigger. The definitions of a class are kept as long as its class loader: the
  handler is not asked again when the class is retransformed, nor when it is replaced by a version with other annotations
  (hot swap).

## SpyProbe

A probe fetches a value from the instrumented method into the record field `dst`. You create probes with `Spy` and
pass them to a stage; you do not implement `SpyProbe`.

* `fetchArg(dst, arg)` fetches an argument. In an instance method index 0 is `this` and the arguments start at 1; in
  a static method the first argument is 0. Primitive arguments are boxed. A SpyDefinition that fetches an argument a
  matched method does not have is not applied to that method (an error is logged).

* `fetchOptArg(dst, arg)` is `fetchArg` for a SpyDefinition that matches methods of different arity: an argument the
  method does not have is `null`.

* `fetchRetVal(dst)` fetches the return value, in `onReturn`.

* `fetchError(dst)` fetches the exception, in `onError`.

## SpyProcessor and SpyDefArg

`SpyProcessor` is the interface of a processor: one method, `Map<String,Object> process(Map<String,Object> record)`.
It returns the record (the same or another one) or `null` to drop it. It is a `@FunctionalInterface`, so a processor can be a
lambda. The stage methods take `SpyDefArg`, which a lambda cannot be assigned to directly, so give the lambda the type
`SpyProcessor` first, as the sample does, or cast it:

```java
SpyProcessor describe = rec -> {
    // read rec.get("REQ"), put your own fields
    return rec;
};
```

`SpyDefArg` is the marker for everything the stage methods accept; it is implemented by `SpyProbe` and
`SpyProcessor`. You do not implement it yourself.

The processors that `Spy` creates cover the common work, so that most Modules need few lambdas:

* `put(dst, value)` stores a constant; `get(dst, src, path...)` stores the value reached from a record field through a
  path of fields, keys, indexes and getters; `format(dst, expr)` stores a formatted string, where `${field}` in
  `expr` references a record field and `${A.b.c}` follows a path (see [Calling Application Objects](appobjects.md));
  `transform(dst, src, regex, expr)` matches field `src` with `regex` and stores the template `expr`; no match leaves
  the record unchanged.

* Filters: `vcmp(field, op, value)` passes only records where `field op value` is true, with `op` one of `>`, `>=`,
  `==`, `<=`, `<`, `!=`; `valSetFilter(field, candidates)` passes records where the value is one of the candidates;
  `stringMatcher(srcField, includes, excludes)` passes records where the field matches an include and no exclude
  (`~` starts a regular expression). A record that does not pass is dropped.

* `strTime(dst)` formats the nanosecond time field `T` as a duration in `dst`; `strClock(dst, src)` formats a clock
  value.

* `markError()` marks the record as an error, as if the method had thrown; `markError(record)` does the same from a
  processor of your own.

* `zorkaStats(...)`, `shelve(...)`, `unshelve(...)` and `subchain(processors...)`. `zorkaStats` updates method call
  statistics kept under an MBean attribute (the constants `ACTION_STATS`, `ACTION_ENTER` and `ACTION_EXIT` select
  what is counted); `shelve` and `unshelve` pass record fields between two methods; `subchain` runs processors in
  order and, when one returns `null`, skips the rest and lets the record go on as it was.

## Re-entry guard

`SpyDefinition.guard(name)` returns a copy of the definition with a re-entry guard. It keeps a Probe from counting a
call twice when the instrumented method is reached through wrappers, for example a JDBC statement that is wrapped by
a pool and then runs on the driver.

* On one thread, a call that starts while a call of a Probe with the same guard name is still active is an inner
  call. All stages of an inner call skip their processors, so nothing is fetched or counted for it.

* The guard is shared by name: it works across definitions and across Modules, and a different name is a separate
  guard. The state is per thread, so two threads calling at the same time each get their own outermost call.

* One guard name per method invocation: a second definition with the same guard on the same method counts as an inner
  call, so only the first one runs its processors. Put processors that must all run into one definition.

* The guard releases when the outer call returns or throws, also when a processor threw or when the entry chain
  dropped the record, so one failing call never leaves the guard stuck.

* The tracer is not affected: an inner call stays a plain Method Call in the Call Tree, only the processors of the
  guarded Probe skip it.

* A definition with a guard is always processed at entry and at exit, even when it has processors in one stage only.
  `guard(null)` and `guard("")` throw `IllegalArgumentException`.

* The guard allocates nothing per call: an unguarded Probe pays one integer compare at entry and a few field reads at
  each exit; a guarded call also updates a per-thread counter.

## Probe Groups

A Probe Group is a named set of definitions that the configuration switches on and off as one. A Module declares a
group with `ctx.group(name)` or `ctx.optionalGroup(name)` and registers its definitions with `group.add(definitions...)`
in place of `spy.add(...)`.

* The name is lower case letters and digits in parts separated by one of `.`, `_` or `-`, for example `http.server`
  or `jdbc.rows`; any other name throws `IllegalArgumentException`.

* `enabled()` reads the configuration at call time. The key is `<name>.instrument`. When it is not set, a group is on,
  and an optional group is on only when `instrument.optional` is on (default `no`).

* `add` registers the definitions through `ctx.spy()` when the group is on, so the processor guard of an Extension
  Module applies as for any other registration; when the group is off it registers nothing and logs one DEBUG line.

* A group is shared by name. Every Module that declares the same name gets the same key and the same state, so
  several server Modules can join `http.server`.

* A name is optional or not for the whole agent start: the first declaration fixes it. A Module that declares the same
  name the other way fails to start with a `ModuleException` that names the group, and the failure is counted as a
  configuration error.

* A definition belongs to at most one group. `add` of a definition that already belongs to another group throws
  `IllegalArgumentException`, whether the group is on or off. Adding it again to the same group changes nothing.

* Definitions registered with `ctx.spy().add` belong to no group.

* `name()` and `optional()` return what was declared.

## Metrics

A Module declares metrics with OpenTelemetry names and feeds them from its Probes. The agent keeps them in one store
for the exporters and the Zabbix keys that read it. The API is new in API 1.1. The declaration is `ctx.metrics()` for
the Module as a whole, or `group.metrics()` for metrics that belong to a Probe Group:

```java
ProbeGroup group = ctx.group("my.server");
Metrics metrics = group.metrics();
CallMetric calls = metrics.call("my.server.request.duration", "s", "my.calls", "http.route", "http.request.method");
CounterMetric hits = metrics.counter("my.server.request.hits", "1", "my.hits", "http.route");
GaugeMetric depth = metrics.gauge("my.server.queue.depth", "{item}", null);
metrics.onCollect(() -> depth.set(queue.size()));

Spy spy = ctx.spy();
group.add(spy.instrument("MY_SERVER")
    .include(spy.byMethod("com.example.Server", "handle"))
    .onEnter(spy.fetchArg("REQ", 1), spy.callEnter(calls),
        spy.get("ROUTE", "REQ", "servletPath"), spy.get("METHOD", "REQ", "method"))
    .onSubmit(spy.callStats(calls, "T", "ROUTE", "METHOD"), spy.count(hits, "ROUTE")));
```

* `call(otelName, unit, zabbixFamily, labelAttrs...)` declares a call metric, an OpenTelemetry histogram of durations:
  per label combination it keeps the number of calls, their total duration and the longest call of the last interval;
  per metric, it keeps the peak number of calls in flight. Its unit is `s` or `ms`. `counter(...)` declares a monotonic counter and
  `gauge(...)` a gauge; their unit is a UCUM unit (`1`, `By`, `{item}`).

* `zabbixFamily` is the prefix of the Zabbix keys of the metric, or null for no Zabbix keys. `labelAttrs` are the
  names of the label attributes, as OpenTelemetry names them (`http.route`, `db.system`); the label values of every
  update are given in this order.

* A disabled group gives inert handles: their methods do nothing, nothing is stored, and the Spy processors below
  pass records through. The group is read at each declaration, as `enabled()` is.

* Updating a metric from your own code is `calls.record(durationNanos, errorType, labelValues...)` (`errorType` is
  null for a success), `calls.setTotals(count, sumNanos, labelValues...)`, `hits.add(delta, labelValues...)`,
  `hits.setTotal(total, labelValues...)`, `depth.set(value, labelValues...)` and `depth.remove(labelValues...)`. The
  `setTotals` and `setTotal` forms replace the values of a series for sources that report totals, such as a JMX
  counter read in `onCollect`; do not mix them with `record` or `add` on one series.

* `onCollect(observer)` runs the observer on the collector thread before each collection, to refresh gauges and
  cumulative metrics. It is removed when the Module stops. An observer that throws is logged once and the other
  observers still run.

* `Spy.callStats(metric, timeField, labelFields...)` records a finished call in `onSubmit`. The time is the `Long`
  nanoseconds in `timeField` (`T`, filled by `spy.instrument`). Each label value is the `toString()` of its record
  field; a field that is null leaves the label absent. The call is an error when the record carries the error stage
  (`spy.markError()` or `spy.markError(record)`); its `error.type` is then the value of the record field
  `Spy.ERROR_TYPE`, or `_OTHER`. Calls with an error are kept as separate series.

* `Spy.callEnter(metric)` in `onEnter` counts the call as in flight, and `callStats` on the same Probe ends it, so the
  metric knows the peak number of calls in flight. It is optional; without it the peak is 0. Every record that
  `callEnter` marks must reach `callStats`: a call leaves the in-flight count only there. Put filters before
  `callEnter` in `onEnter`, or after `callStats`; a filter in between (in `onReturn`, `onError`, or in `onSubmit`
  ahead of `callStats`) leaves the count raised for good and the peak drifts upward. `Spy.count(metric,
  labelFields...)` adds one to a counter per record.

* The processors never throw into the application. A record without the time field (or with a time that is not a
  `Long`), without one of the label fields, or whose label value cannot be turned into a string is passed on
  without an update. A null or inert metric gives a processor that passes records through.

* Label values must be bounded: route templates, method names, status classes, a database system. Never put a raw URL,
  SQL text, a user name or an id in a label. A metric keeps at most `metrics.series.max` series (default `1000`; read
  when the metric is created); the label combinations beyond it are counted in one series whose only label is
  `otel.metric.overflow=true`, the agent logs one warning for the metric, and the agent diagnostics counter
  `MetricOverflows` counts every update that went there. Totals set with `setTotals` or `setTotal` for a combination
  beyond the cap are not kept (cumulative totals cannot be summed). Error types count as part of the combination.

* A metric is shared by name. Declaring an equal metric (same kind, name, unit, family and labels, in this order) from
  another Module or group returns the same metric, with the same series. The metric is removed, with its series and
  observers of the Module, when the last Module that declared it stops.

* A declaration that differs from the existing metric of the same name is a configuration error: it is logged,
  counted as `ConfigErrors` (for an Extension also in its configuration errors) and returns an inert handle. A
  `zabbixFamily` that another metric already uses is also a configuration error; the metric works, but no Zabbix keys
  are registered for it.

## State gauges

A Module that wants gauges of live library objects (connection pools, executors, servers, caches) tracks the objects
in a gauge set; the agent reads their getters on every collection cycle and exports them through the metrics above.
The API is new in API 1.1:

```java
ProbeGroup group = ctx.group("my.pool");
GaugeSet pools = group.metrics().gaugeSet("my.pool", "db.client.connection.pool.name")
    .gauge("db.client.connection.count", "{connection}", "state=used", "numActive")
    .gauge("db.client.connection.count", "{connection}", "state=idle", "numIdle")
    .gauge("db.client.connection.max", "{connection}", null, "maxTotal");

Spy spy = ctx.spy();
group.add(spy.instrument("MY_POOL")
    .include(spy.byMethod("com.example.Pool", "start"))
    .onEnter(spy.fetchArg("THIS", 0), spy.get("NAME", "THIS", "poolName"))
    .onReturn(spy.trackState(pools, "THIS", "NAME")));
```

* `gaugeSet(zabbixFamily, instanceLabel)` declares a set. `instanceLabel` is the OpenTelemetry attribute that holds
  the instance name; `zabbixFamily` is the prefix of the set's Zabbix keys, or null for none.

* `gauge(otelName, unit, constLabels, getterPath...)` adds a gauge: a metric `otelName` labelled with the instance
  label, then the names of `constLabels` (comma-separated `name=value` pairs, or null). Several gauges may share a
  name with different const label values. `getterPath` is a path of fields and getters as `Dyn.get` follows it
  (`numActive` reads `getNumActive()`, `isNumActive()`, a public no-argument method named `numActive()`, or the
  field, in this order). A path element ending in `()` (a method call) is
  a configuration error and the gauge is not added; so are a missing argument, malformed const labels, a const label
  named like the instance label, and a gauge whose Zabbix key another gauge of the set already has.

* `optionalGauge(otelName, unit, constLabels, getterPath...)` is the same for a getter that answers `-1` when its
  library does not have the value: a reading of exactly `-1` removes that series for the cycle, so it is neither
  exported nor answered by its Zabbix key. `gauge` exports `-1` as any other number.

* `Spy.trackState(set, objField, instanceField)` tracks the object of a record field, typically where the object is
  constructed or started; `set.track(obj, instance)` does the same from glue code. Tracking only puts the object on a
  lock-free queue: no getter is read on the application thread. A record without the object passes unchanged.

* The collector holds a tracked object by weak reference, so tracking never keeps it alive. A queued object is held
  strongly until the next cycle takes it, at most one interval. When the object is garbage collected, its series are
  removed at the next cycle.

* The instance name is the `toString()` of the instance field, taken on the collector thread. A null or empty one
  gives `<SimpleClassName>@<identityHashCode hex>`; a name another live object already has gets `#2`, `#3`, ….
  Tracking an object that is already tracked does nothing.

* On each cycle every gauge reads its path with `Dyn.get` on the collector thread, which holds no lock of its own
  while doing so: a `Number` sets the series, a `Boolean` sets 1 or 0, anything else (null, a missing member, a getter
  that throws) removes that series for the cycle. The collector never calls methods with arguments, but a path
  element can call a no-argument method of that name: never name one that changes state (`clear`, `shutdown`).
  Choose getters that are cheap reads and take no heavy locks: they run on every cycle.

* A set tracks at most `metrics.series.max` live objects, and queues at most as many objects per interval. Further
  objects are not tracked, the agent logs one warning for the set (saying which bound was hit), and the agent
  diagnostics counter `StateDropped` counts them. Repeated tracking of one object in an interval counts against the
  queue bound, so track where an object is constructed or started. A slot frees when its object is collected.

* Zabbix keys: `<zabbixFamily>.<stat>[<instance>,<const label values…>]`, `stat` being the last segment of the
  gauge's name (`db.client.connection.count` → `my.pool.count[pool-1,idle]`); an instance or series that is not there
  answers null. `<zabbixFamily>.discovery` lists the live instances, one row each, with the macro made from the
  instance label (`{"data":[{"{#NAME}":"pool-1"}]}`). The family shares its namespace with the families of metrics: a
  family already in use is a configuration error, and the set is exported without Zabbix keys.

* A disabled group gives an inert set: nothing is declared, tracked or exported. When the Module stops, its sets'
  objects, series and keys are removed.

## Obsolete keys and Module aliases

Two calls retire what the configuration used to say.

* `ctx.config().obsolete(key, hint)` declares a configuration key that no longer has any effect. When the
  configuration has the key (a blank value too) the agent logs one WARN,
  `Configuration key '<key>' is obsolete and ignored: <hint>`, once per key at each agent start or reload, however
  many Modules call it. It is not a configuration error and the value is not read.

* `ModuleCatalog.withAlias(oldId, newId)` returns a catalog with the same entries and an alias from a Module id that
  existed to the id of the Module that replaces it. The catalog that owns the new Module declares it. `aliases()`
  returns the map, empty by default.

* Aliases are resolved only where the configuration names Module ids: the key `modules` and the rules
  `auto.<prefix> = <id>`. An old id creates the new Module and logs one WARN,
  `Module id '<old>' is obsolete, using '<new>'`, per old id and agent start; listing both ids creates the Module
  once. `entry` and `create` of the registry stay exact.

* The agent ignores an alias, with one configuration error and a log line, when its old id is the id of an entry or
  already an alias (the first catalog wins) or is malformed, or when its new id is not the id of an entry, so aliases
  never chain. The aliases of an Extension must have both ids under `<extId>/`; others are refused like entries
  outside the namespace.

## Tracer

`ctx.tracer()` returns the `Tracer`. Its processors go into the stages of a `SpyDefinition`; they start traces and
attach attributes to the current trace.

* `begin(name)` and `begin(name, minimumTraceTime)` start a trace named `name`; with a time, the trace is kept only
  when it takes at least that many milliseconds.

* The name of a trace is its Trace Type, one of the constants of `TraceTypes` (`HTTP`, `DB`, `MESSAGING`, `RPC`,
  `GRAPHQL`, `WEBSOCKET`, `JOB`, `ASYNC`, `INTEGRATION`, `MAIL`, `STARTUP`, `SPRING`, `BREAKER`, `APP`; `TraceTypes.ALL` lists
  them). `APP`, for operations of the application itself, is new in API 1.2. The technology is an attribute,
  not a type: `db.system.name`, `messaging.system`, `rpc.system`.

* `attr(attrName, srcField)` attaches the record field `srcField` as the attribute `attrName`, like the sample's
  `sample.request`. `formatAttr(attrName, srcFormat)` attaches a formatted string, with `${field}` referencing the
  record, `formatAttrs(cattrs, eattrs...)` attaches several attributes at once and `procAttr(flags, prefix, src,
  path...)` attaches the entries of a map or list held by a record field (the flags `PA_MAP_OF_ANY` and
  `PA_MAP_OF_LISTS_1` say how to read it). `copyAttrs(AttrCopy)` copies the entries of an application object
  (`lowerCase()` lower-cases the copied names, as header attributes need); see
  [Calling Application Objects](appobjects.md).

* `flags(flags)` sets flags of the current trace and `traceFlags(traceName, flags)` those of the trace named
  `traceName`. `markError()` marks the current trace as erroneous. `filterBy(srcField, defval, yes, no, maybe)`
  decides from a record field whether to submit or drop the current trace.

* `dtraceInput(defFlags, addFlags)` reads the distributed trace context from the incoming headers in the record.
  `injectContext(spanKind, carrierField, access)` writes it to an outgoing carrier and `linkFrom(carrierField,
  access)` links the Span to the context a carrier holds; see Trace headers below. `dtraceOutput(delFlags, addFlags)`
  is deprecated in favour of `injectContext`.

* `ifInTrace()` passes the record on only when the calling thread is inside a trace of any Trace Type (a Span begun
  on it, a resumed hand-off child included) and stops the chain otherwise; an Async Span that is open on another
  thread does not count. Put it before processors that only make sense in a Span. The direct form is `inTrace()`.

* `exclude(patterns...)` excludes classes and methods from tracing. A pattern is `my.package.MyClass`, optionally
  followed by `/` and a method name pattern (`my.package.MyClass/myMethod`), optionally preceded by a priority and a
  colon (`999:my.package.MyClass/myMethod`); class and method patterns follow the rules above.

The constants of `Tracer` are the trace flags `SUBMIT_TRACE` and `ERROR_MARK`, the span kinds `DFK_CLIENT`,
`DFK_SERVER`, `DFK_PRODUCER`, `DFK_CONSUMER`, `DFK_JOB` and `DFK_COMPONENT`, the header names of context propagation
(`CTX_HEADERS` and the prefix `DH_UBER_CTX`) and the `PA_*` flags of `procAttr`.

### Calls from processors of your own

A lambda processor can call the tracer directly: `newAttr(attrName, value)` attaches an attribute to the current
trace, `newFlags(flags)` sets its flags, `traceBegin(name, minimumTraceTime)` starts a trace (the time here is in
nanoseconds, unlike `begin`, which takes milliseconds) and `procHeader(rec, name, index, value, prefix)` handles one
request or response header: it attaches the first value as an attribute and copies trace context headers into the
record. `link(traceId, spanId)` adds a link to the current Span (see Trace headers). These are for the code of your
own processors, not for the stage declarations.

`newAttr` looks its name up on every call. When the name is fixed, ask for its id once with `attrId(attrName)`, keep it in
a final field and call `newAttrById(attrId, value)`. An id is valid only for the `Tracer` that gave it. Both are new in
API 1.2.

Two more calls are new in API 1.2. Both act on the current method, which must be traced:

* `traceBeginIfNone(name, minimumTraceTime)` is `traceBegin` for a method on which another Module may have begun a Span:
  it begins one only when the method has none and returns whether it did, while `traceBegin` logs an error then. The
  time is in nanoseconds; a negative one keeps the configured limit (`tracer.min.trace.time`), or that of the
  enclosing Span. Call it at method entry.

* `traceErrorExpected()` says, on the error path, that the exception leaving the method is expected: the Span begun on
  this method is not marked as an error because of it, neither by the agent nor in zico, which still shows the
  exception. An error marked with `markError()` or `ERROR_MARK` still counts, and an enclosing Span that the exception
  escapes from is judged on its own. It does nothing in a method without a Span of its own, and with
  `tracer.type = streaming`.

### Async Span

An Async Span is a Span that one thread begins and another ends: a listener, a callback, the terminal signal of a
Publisher. It has a start and an end time, attributes and an error, but no calls inside it. Use it when the work of
a request finishes on another thread, where a Span that begins and ends in one method cannot cover it. zico shows it
as a Span of Trace Type `traceType`, a child of the Span that was current when it began.

* The processors `asyncBegin(traceType, keyField)`, `asyncAttr(keyField, attrName, srcField)` and
  `asyncEnd(keyField, errorField)` go into the stages of a `SpyDefinition`. A lambda processor calls the same through
  `asyncSpanBegin(traceType, key)`, `asyncSpanAttr(key, attrName, value)` and `asyncSpanEnd(key, error)`. All six are
  new in API 1.1.

* The key is an object of the application that both places can reach, for example the listener or the request. It is
  compared by identity, never by `equals`, and held weakly: the agent never keeps the object alive.

* An Async Span begun inside another Span has a context that is a child of that Span's: it keeps its trace state and a
  copy of its baggage. So does the context of a resumed child Span (see Context hand-off).

* `asyncBegin` with a null key does nothing, and so does a begin on a key that already has an open Async Span: the
  first begin wins, so a hook that fires under both the `javax` and the `jakarta` name begins one Span, not two.

* The error of `asyncEnd` is the record field `errorField`: none when the field is not given, null or
  `Boolean.FALSE`, an error with a recorded exception for a `Throwable`, an error for any other value. An error keeps
  the Span, like `markError()` does.

* The method shown is the one of the Probe that began the Span (the direct form: the innermost traced method of the
  calling thread, else `<key class>.async`).

* An Async Span is dropped without a trace when it is not ended within `tracer.async.timeout` (default 300000 ms),
  when its key object is garbage collected, and when `tracer.async.max` (default 10000) are open already. The counters
  `AsyncBegun`, `AsyncEnded`, `AsyncExpired`, `AsyncCollected` and `AsyncOverflow` of the agent diagnostics MBean
  count these; `AsyncOverflow` also counts the Spans of a group beyond 256 that wait for their parent. A Span known to
  stay open for long can be given a limit of its own (`asyncSpanTimeout`, see below).

* An Async Span is submitted or dropped together with the trace it began in: it follows the decision about its
  parent, unless it is longer than `tracer.min.trace.time` or ended with an error, which keeps the whole trace.

* It needs `tracer = yes` and the local tracer; with `tracer = no` or `tracer.type = streaming` it does nothing.

* It never wraps or replaces an object of the application: a Probe at the place that begins the work fetches the key,
  another Probe at the place that ends it fetches the same key. For example, a listener registered in one method and
  completed in another:

```java
Tracer tracer = ctx.tracer();
spy.add(spy.instrument("LISTENER_BEGIN")
    .include(spy.byMethod("com.example.Client", "send"))
    .onEnter(spy.fetchArg("LISTENER", 2), tracer.asyncBegin("callback", "LISTENER")));
spy.add(spy.instrument("LISTENER_END")
    .include(spy.byMethod("com.example.Listener", "onComplete"))
    .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg("ERR", 1), tracer.asyncEnd("THIS", "ERR")));
```

Six more calls, all new in API 1.1, each with a processor and a direct form. They follow the rules above (key,
bounds, expiry, trace group, `tracer = yes` and the local tracer); with `tracer = no` or `tracer.type = streaming` they
do nothing, and a carrier or key of the application that fails never makes them throw.

**Detach** keeps a thread's Span open past the method that began it, for example a servlet request that goes async:

* `asyncDetach(keyField)` goes into the return and error stages of the method whose frame began the Span (`begin` on
  the same Probe). When that method returns, its Span is neither submitted nor dropped: it becomes the open Async Span
  of the key, with its Call Tree, attributes, ids and trace group. `asyncAttr`, `asyncEnd` (on any thread, the end
  time is the end of the Span) and `resume` on the key then work on it. The direct form `asyncSpanDetach(key)` acts on
  the Span of the innermost traced method of the calling thread; call it only on that method's return or error path.

* Nothing happens for a null key, when the Probe's method frame began no Span (an untraced method never detaches
  its caller's Span), or when the key has an open Async Span already: the Span then ends as usual.

* The key is taken at the processor, so an `asyncEnd` that comes before the method has returned is kept, and the
  Span goes out once, when the method returns. `AsyncBegun` counts the detach, `AsyncEnded` the end; a detached Span
  that is not ended within `tracer.async.timeout` is never emitted and counts in `AsyncExpired` (or `AsyncCollected`).

* A detached Span that began the trace takes the submit decision of its trace group at its end, by its own rule
  (`tracer.min.trace.time` or the minimum time of its `begin`, `SUBMIT_TRACE`, an error), so Spans of the group that
  ended earlier wait for it. A detached nested Span leaves the Call Tree of its parent and follows the decision about
  its parent's trace. It goes out as the thread's trace would have, to every output.

**Inbound begin** continues the trace of an incoming call that is handled on other threads (WebFlux, gRPC servers):

* `asyncBeginFrom(traceType, keyField, carrierField, access)` is `asyncBegin` with the carrier of the call in
  `carrierField`, read through a `CarrierAccess` (see Trace headers). On a thread in no Span the Async Span is a Root
  Span that continues the carrier's context: `x-b3-*`, `b3`, `uber-trace-id` or `traceparent` (with `tracestate`), the
  first found in that order, as for a synchronous incoming request. It has the carrier's trace id, the carrier's span
  id as parent and a new span id. Without a parseable context (also a `b3: 0` drop context, or a carrier that throws)
  it begins a new trace.

* On a thread inside a Span it is a child of that Span, and a parseable carrier context becomes a link. The link is
  taken in another order, the one `asyncInject` uses to find a context already present: `traceparent`, `b3`, `x-b3-*`,
  then `uber-trace-id`.

* Every Span it begins gets `span.kind=SERVER`, and the server kind in its context (the Zipkin output reads it there).
  The direct form is `asyncSpanBeginFrom(traceType, key, carrier, access)`. Baggage (`uberctx-*`) is not read from the
  carrier, as `CarrierAccess` cannot list header names.

* `asyncBeginFrom(traceType, keyField, carrierField, access, spanKind)` takes the kind of the Span: it is the value of
  `span.kind` and the kind in the context, for a Span that continues the carrier's context and for one begun inside
  another Span. A received message uses `Tracer.DFK_CONSUMER`. The direct form is `asyncSpanBeginFrom(traceType, key,
  carrier, access, spanKind)`.

**Begin in a context** gives an Async Span a parent that is not the Span of the calling thread:

* `asyncBeginIn(traceType, keyField, contextKeyField)` is `asyncBegin`, but the new Span is a child of the context
  bound to the object in `contextKeyField` and belongs to that trace, whatever trace the thread is in: a hand-off
  (`handOff`, see Context hand-off) or an open Async Span. Use it when the work begins on a thread that serves another
  request, as when a connection pool passes a released connection on. The binding stays, so several Spans can begin in
  one context. With a context key that is null, not bound or expired it is `asyncBegin`. The direct form is
  `asyncSpanBeginIn(traceType, key, contextKey)`.

**Inject** writes an Async Span's own context into an outbound call (async HTTP clients, gRPC and RSocket clients):

* The agent never overwrites a trace header the application set. The rule holds for every write of a context, by
  `injectContext`, by `asyncInject` and by a Module that writes headers itself, and for each header of
  `Tracer.CTX_HEADERS` and each `uberctx-*`. With `traceparent`, `b3`, `x-b3-traceid` or `uber-trace-id` present the
  carrier holds a context and nothing is written; otherwise only the headers it does not hold are written, so a
  `tracestate` or `x-b3-sampled` of the application is kept. A Module that writes headers itself sets one only when
  `get` returns `null` for it. The agent writes no `baggage` header.

* `asyncInject(keyField, spanKind, carrierField, access)` writes the trace id and span id of the key's open Async
  Span into the carrier, with the rules of `injectContext`: the rule above holds, the context of a carrier that has
  one of its own becomes a link of the Async Span, and a carrier that cannot be written is skipped. It sets `span.kind` of the Async Span from `spanKind` (`DFK_CLIENT`,
  `DFK_PRODUCER`). Without an open Async Span it does nothing. The direct form is `asyncSpanInject(key, spanKind,
  carrier, access)`.

* The headers are those of the propagation mode of the Span's context (the one of the inbound call it continues);
  without one, those of `tracer.propagation`. Modules call it only with `tracer.distributed` on, as `injectContext`.

* A Span made from a parent keeps the parent's trace state and baggage, and they go out with the headers: `tracestate`
  in the W3C mode, `uberctx-*` in the Jaeger mode (the B3 modes write neither). That is so also for an Async Span begun
  inside another Span, such as the client and producer Spans of Kafka, Pulsar, gRPC, AMQP 1.0 and the async HTTP
  clients. RSocket requester Spans are the exception: in every propagation mode they send only one Zipkin tracing entry
  (`message/x.rsocket.tracing-zipkin.v0`: the ids and the sampling flags), so neither `tracestate` nor `uberctx-*`.

**Get and duration** read an Async Span at its end, for metrics counted once per Span:

* `asyncGet(keyField, attrName, dstField)` copies an attribute of the key's open Async Span into the record; it sets
  nothing without an open Async Span or attribute. The direct form `asyncSpanGet(key, attrName)` returns it, or null.
  Between `asyncDetach` and the return of its method, it sees the attributes the Span had at the detach and those
  set through the key since; one that the thread's own Probes set after the detach shows only after the return.

* `asyncEnd` puts the duration of the Span it ended (a `Long`, in nanoseconds) into the record field
  `Tracer.ASYNC_DURATION`, only when this call ended an open Async Span. A `callStats` after `asyncEnd` that takes its
  time from this field counts each Span once, and a late second terminal event counts nothing. The direct form
  `asyncSpanEnd(key, error)` returns the duration, or -1 when it ended nothing. With `tracer = no` the field is never
  set, so such metrics count nothing.

* When `asyncEnd` ends an open Async Span with an error (the error field holds something that is not null and not
  `Boolean.FALSE`), it also marks the record as an error, as `markError()` does, so that the `callStats` after it counts
  the call as failed. For a `Throwable` with `Spy.ERROR_TYPE` still unset, the field gets the class name of the error;
  for another kind of error it stays as the Probe set it (`callStats` uses `_OTHER` without it). A second `asyncEnd` on
  the same key changes nothing in the record.

* A messaging receive or process Probe reads the labels of the Span, ends it and counts it once, with its error:

```java
spy.add(spy.instrument("MY_CLIENT_DONE")
    .onEnter(spy.fetchArg("REQ", 1), spy.fetchArg("ERR", 2),
        tracer.asyncGet("REQ", MessagingMetrics.SYSTEM, MessagingMetrics.SYSTEM),
        tracer.asyncGet("REQ", MessagingMetrics.DESTINATION, MessagingMetrics.DESTINATION),
        tracer.asyncEnd("REQ", "ERR"),
        messaging.processStats(spy, Tracer.ASYNC_DURATION))
    .include(spy.byMethod("my.Client", "done")));
```

* A send Probe counts with `messaging.countSent(spy)` after `asyncEnd`. A failed send is counted with `error.type`,
  taken from `Spy.ERROR_TYPE` (set by `asyncEnd` for a `Throwable`, or by the Probe); a send without it is counted with
  the label absent.

**Rekey** moves an Async Span to another key (RSocket requester, where the request object changes):

* `asyncRekey(oldKeyField, newKeyField)` moves the open Async Span (or hand-off) of the old key to the new key, with
  its start time, attributes and context; its expiry still counts from its begin. It does nothing when the old key has
  none, the new key has one already, or either key is null. The direct form is `asyncSpanRekey(oldKey, newKey)`.

**Longer limit** keeps a Span that stays open for long, such as the server Span of a streaming response (API 1.1,
direct form only):

* `asyncSpanTimeout(key, timeoutMs)` gives the open Async Span of the key its own limit in place of
  `tracer.async.timeout`, still counted from its begin (or detach), and kept over a rekey. It only lengthens: a value
  not above the limit the Span has changes nothing. It does nothing without an open Async Span or for a null key.

### Context hand-off

Work that one thread submits and another runs, such as a task given to a pool or to a new thread, is not part of the
Span that submitted it, because the worker thread has no trace of its own. Context hand-off connects them: at the
submit point a Probe binds the current Span to the task, and at the start of the method that runs the task a second
Probe resumes it as a child Span with a full Call Tree, ended when that method returns. zico shows the child under the
Span that handed the work off, with the worker's thread.

* The processors `handOff(keyField)` and `resume(keyField, traceType)` go into the stages of a `SpyDefinition`;
  `handOffContext(key)` and `resumeContext(key, traceType)` are the same for a lambda processor. All four are new in
  API 1.1. `handOff` goes at the submit point, with the task fetched into `keyField`. `resume` is the first processor
  at entry of the receiving method, with `this` fetched into `keyField`; the receiving method must be traced, because
  the child Span is begun on its frame. `resumeContext` is called only at method entry, as `traceBegin`.

* An executor is covered by two Probes: `execute` with `handOff` on the `Runnable` argument, and `run` of the task
  class with `resume` on `this`. Neither the executor, the `Runnable` nor the thread is wrapped or replaced; the task is
  only looked up by identity.

```java
Tracer tracer = ctx.tracer();
spy.add(spy.instrument("TASK_SUBMIT")
    .include(spy.byMethod("com.example.Pool", "execute"))
    .onEnter(spy.fetchArg("TASK", 1), tracer.handOff("TASK")));
spy.add(spy.instrument("TASK_RUN")
    .include(spy.byMethod("com.example.Task", "run"))
    .onEnter(spy.fetchArg("THIS", 0), tracer.resume("THIS", "worker")));
```

* `handOff` does nothing for a null key or when the thread is in no Span. A later `handOff` on the same key rebinds it
  to the newer Span. A task that stays bound makes one child Span per run: running it twice, or a periodic task,
  gives one child Span per `resume`, each with its own span id.

* A key that holds an open Async Span (see Async Span above) keeps it: `resume` on that key makes a child of the Async
  Span, not of the Span that handed off, and a later `handOff` does not replace it. After `asyncEnd`, `resume` on that
  key makes no Span.

* `resume` does nothing when the thread is already inside a trace, for example when a caller-runs policy runs the
  task on the submitting thread: the work is in a Call Tree already. It also does nothing, and counts a
  `ResumeMisses`, when the key is not bound or its binding has expired.

* Hand-offs live in the table of Async Spans: they are held weakly by the key object and expire after
  `tracer.async.timeout`, and the table holds at most `tracer.async.max` entries (see Async Span above). The counters
  `HandOffs`, `Resumes` and `ResumeMisses` of the agent diagnostics MBean count hand-offs stored or rebound, child
  Spans begun and resumes that found nothing; `AsyncExpired`, `AsyncCollected` and `AsyncOverflow` count these
  entries too.

* `resume(keyField, traceType, waitAttr, once)` and `resumeContext(key, traceType, waitAttr, once)`, also new in API
  1.1, add two options; the direct form returns true when it began a Span. `waitAttr` names an attribute that gets the
  queue wait: the whole milliseconds between the latest `handOff` of the key and the resume. With `once` true the
  hand-off is removed when it is resumed: use it for a key that stands for one run, because it frees the place in the
  table at once; a second resume counts a `ResumeMisses`. An open Async Span on the key is never removed and gives no
  queue wait, and a thread that is already inside a trace keeps the hand-off.

* A child Span is submitted or dropped together with the trace that handed off, by the same rule as an Async Span:
  it is kept when it is longer than `tracer.min.trace.time` or marked with `markError()` or `SUBMIT_TRACE`, which
  keeps the whole trace, and otherwise it follows the decision about its parent. An exception thrown from the
  receiving method does not keep it by itself. `tracer.flags` does not apply to child Spans: they keep interim
  records and have no `thread.name` attribute.

* It needs `tracer = yes` and the local tracer; with `tracer = no` or `tracer.type = streaming` it does nothing.

### Trace headers

A client or producer Probe writes the trace context into the outgoing request or message with `injectContext`, and
never overwrites a context the application put there itself. What it reads and writes is described by a
`CarrierAccess`, which a Module implements for its client class.

* `CarrierAccess` has two methods: `get(carrier, name)` returns the value of a header or `null` when it is absent, and
  `set(carrier, name, value)` writes one. The names are lower case: those of `Tracer.CTX_HEADERS` (`traceparent`,
  `tracestate`, `b3`, `x-b3-traceid`, `x-b3-spanid`, `x-b3-parentspanid`, `x-b3-sampled`, `x-b3-flags`,
  `uber-trace-id`) and `Tracer.DH_UBER_CTX` followed by a baggage key. An implementation applies the case rules of its
  carrier: HTTP header names are case-insensitive, message properties are not. Either method may throw. `CarrierAccess`
  is new in API 1.1, as are `injectContext`, `linkFrom` and `link`.

* `injectContext(spanKind, carrierField, access)` goes after `begin` and after the Probe has fetched the carrier into
  `carrierField`. `spanKind` is `DFK_CLIENT` or `DFK_PRODUCER`. With a distributed context (from `dtraceInput` or an
  earlier Span) it makes the context of the outbound call, with a new span id, sets it as the state of the current
  Span, puts it into the record as `DTRACE` and sets the `span.kind` attribute. Then it writes the headers of the
  `tracer.propagation` mode into the carrier. Without a current Span it does nothing. A current Span that has a
  context already keeps it, also when the Probe is on a method nested in the Span, and the headers carry it: an
  Async Span begun inside the Span before the injection (which named that context as its parent) and the receiver
  then have the same parent.
  `dtraceOutput` (deprecated) wrote the headers into the record and overwrote those already there; use `injectContext`.

* When no context is found above the current Span (no `dtraceInput`, no earlier Span with a context), `injectContext`
  gives the Span a context of its own first, in the `tracer.propagation` mode. A lone root Span gets new trace and span
  ids. A Span nested in Spans that have no context yet (a job, a scheduled task, an `@Async` method) first gives
  them contexts, outermost first, and joins their trace with the nearest of them as its parent. The headers carry the
  Span's own ids, so the receiver's parent is this Span, as for a Span nested in another one. A synchronous publish
  Span of a message client that can be the root of a trace, or sit in a context-less Span, uses this.

* A carrier that already holds a trace context is left as it is. The agent looks for `traceparent`, `b3`,
  `x-b3-traceid` (with `x-b3-spanid`) and `uber-trace-id`, in that order, and the first header found is the context of
  the carrier: nothing is written, and its trace and span ids become a link of the current Span. A header that cannot
  be parsed is kept without a link; for the link only the two ids must parse (a `b3` without sampling state, an
  `uber-trace-id` with parent `0` give one). Which headers a carrier without a context gets is the rule under Inject
  (Async Span, above).

* A carrier that cannot be written or read (read-only headers, a JMS message already sent, an
  `UnsupportedOperationException` from the application's class) is skipped. The exception does not reach the
  application, the Span is still recorded, and the first failure of a processor is logged at debug level only. It is
  not counted as an agent error. An implementation built on `Dyn` writes with `Dyn.callOrThrow`, so that the failure
  reaches the processor; `Dyn.call` would log it as a warning and the processor would go on writing.

* `carrierField` may be `null` (with a `null` access): the processor then makes the context and `span.kind` and
  writes nothing. Probes of calls that carry no headers, such as SQL and LDAP, use it so that the Span has a context.
  Every Span that can be begun inside another one needs a context, from `dtraceInput` or `injectContext`: without one
  it is sent with new trace ids and no parent, outside the Trace of the Span around it. Give an internal Span, which
  is neither a request nor a client call, the kind `DFK_COMPONENT`, and a server Span that reads no context from its
  request the kind `DFK_SERVER`.

* `linkFrom(carrierField, access)` is for receivers of messages that were sent by other Spans, for example a batch
  listener. It reads the context of the carrier in the field and adds its trace and span ids as a link of the
  current Span. A `java.util.Collection` or an array in the field gives one link per element; an element without a
  parseable context is skipped. `link(traceId, spanId)` is the direct call for processors of your own (hex ids; a null
  or empty id is ignored).

* A Span keeps its links in the attribute `zorka.links`: `<traceId>-<spanId>` pairs in lower case, separated by
  spaces, in the order they were added. A link the Span already has is not added again. At most 16 are kept;
  `zorka.links.dropped` counts the rest and is absent when nothing was dropped. Links need `tracer = yes` and the
  local tracer; with the streaming tracer, and without a current Span, `link` and `linkFrom` do nothing. zico shows
  links as plain attributes.

* The agent's own traffic is not traced. Every thread the agent creates is an `AgentThread`, and the tracer drops all
  calls made on it, so the requests of the zico, Zipkin and Zabbix outputs, Prometheus push and the agent's HTTP service
  produce no Span and no headers.

```java
Tracer tracer = ctx.tracer();
Dyn dyn = ctx.dyn();
CarrierAccess headers = new CarrierAccess() {
    public String get(Object request, String name) {
        Object v = dyn.call(request, "getHeader", name);
        return v != null ? v.toString() : null;
    }
    public void set(Object request, String name, String value) {
        dyn.callOrThrow(request, "setHeader", name, value);
    }
};
spy.add(spy.instrument("CLIENT_SEND")
    .include(spy.byMethod("com.example.Client", "send"))
    .onEnter(spy.fetchArg("REQ", 1), tracer.begin("http"),
        tracer.injectContext(Tracer.DFK_CLIENT, "REQ", headers)));
```
