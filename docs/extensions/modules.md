---
layout: docs
title: "Modules and Catalogs"
short: "Modules"
comment: "AgentModule, ModuleCatalog and ModuleContext"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 20
---

A Module is a Java class that configures instrumentation or an agent subsystem. An Extension adds Modules to the
agent through a Module Catalog. This page describes the types behind that: `AgentModule`, `ModuleCatalog`
(with `ModuleFactory`, `ListModuleCatalog` and the catalog `Entry`), `ModuleContext` and what it hands out
(`ModuleConfig`, `ModuleLog`, `TaskHandle`), `ModuleException` and `ApiVersion`. All of them are in the package
`com.jitlogic.zorka.api`.

## AgentModule

`AgentModule` is the base class of every Module. Its constructor takes the `ModuleContext` and does all the setup:
reads configuration, registers Spy definitions, schedules tasks, requires other Modules. A constructor that throws
(any `Throwable`, a `LinkageError` too) makes the agent log the error, count it in the diagnostics counter
`CONFIG_ERRORS` and go on without that Module.

* `id()` returns the Module id of the catalog entry.

* `stop()` does nothing by default. Override it to release what the Module holds. It is called when the agent stops
  or reloads, after the Modules that required this one have stopped.

* The protected field `ctx` holds the context.

The constructor may run in the middle of the class load that triggered it. It uses application class names only as
strings; see [Class Loading Safety](classloading.md).

## ModuleCatalog

A Module Catalog lists the Modules an Extension (or the agent) provides. The class named by the manifest entry
`Zorka-Extension-Catalog` implements `ModuleCatalog`, has a public constructor without arguments and returns its
entries from `entries()`. The agent calls `entries()` once, when it loads the Extension, and keeps the result.

`ModuleCatalog.of(entry...)` builds a catalog from entries (it returns a `ListModuleCatalog`, a class of the API you
never name yourself) and `ModuleCatalog.entry(id, className, factory, triggers...)` creates an entry:

* `id` is the Module id: lower case letters and digits in words separated by one of `.`, `/`, `_` or `-`, for example
  `sample/tomcat`. A malformed id is an `IllegalArgumentException`. The id of an Extension Module must start with
  `<extId>/`, see Namespacing below.

* `className` is the name of the Module class as `Class.getName()` gives it, written as a string.

* `factory` is a `ModuleFactory`, the lambda `ctx -> new X(ctx)`. Write the lambda and not the method reference
  `X::new`: the lambda loads `X` when it runs, the method reference when the catalog is built. The factory may throw
  any exception; the agent treats it as a failed Module. The object it returns must be of the class named by
  `className`, otherwise the Module is refused.

* `triggers` are Module Trigger prefixes: names or beginnings of class names. The first time the application loads a
  class whose name starts with one of them, the agent creates the Module.

The entry has the getters `id()`, `className()`, `factory()` and `triggers()`.

`aliases()` returns the aliases of the catalog, a map from an old Module id to the id of the Module that replaced it;
it is empty unless the catalog was built with `withAlias(oldId, newId)`, which returns a new catalog with the alias
added and refuses a null id with `IllegalArgumentException`. The configuration may still name the old id in `modules`
and `auto.<prefix>`; the agent creates the new Module and warns once. The rules are in
[Instrumentation](instrument.md).

A catalog never loads Module classes: it names them as strings and creates them with lambdas, so the agent can
resolve `require(Class)` before the class of a Module is loaded.

## Module ids, Zabbix Keys and namespacing

The agent builds one Module Registry at each start and reload. It gives it the built-in catalog first and then the
catalogs of Extensions. A Module id that two catalogs both have is logged and the second entry is ignored.
Extensions live in their own namespace:

* The id of every Module of the Extension `sample` starts with `sample/`. An entry whose id does not, or whose id is
  the id of a built-in Module, is refused: the agent logs it, counts it in `CONFIG_ERRORS` and in the configuration
  errors of the Extension, and loads the other entries.

* Every Zabbix Key of an Extension Module starts with `<extId>.`, for example `sample.requests`. A key that does not,
  or that is already taken, is refused in the same way. A key of a built-in Module wins over a key of an Extension
  with the same name, whatever the order of creation. See [Zabbix Keys and JMX](zabbix.md).

* Extension Modules cannot shadow built-in ones. The Module triggers of an Extension add to the built-in ones.

## Module Triggers and configuration

A Module is created by the first of these:

* the key `modules` (a comma separated list of Module ids, default `init`) at start and reload;

* a Module Trigger, when the application loads a matching class, if the key `modules.auto` is on (default `yes`);

* another Module that calls `require`.

An administrator can add or replace trigger rules in `zorka.properties` with `auto.<class name prefix> = <Module id>`,
and can name an Extension Module id in `modules` or in an `auto.*` rule. The rule for a prefix replaces the triggers
that catalogs gave that prefix. An unknown Module id in `modules` or in an `auto.*` rule is a configuration error.
The administrator side is described in [Getting Started](../install/common/start.md) of the installation guide.

A Module Trigger that fires for a class is matched by the beginning of the class name (`startsWith`). Triggers are
checked when the transformer sees a class being loaded, so a Module constructor runs on the application thread that
loads the class. If a trigger fires while another Module is being created, the Module is queued and created when
the outermost creation returns.

## ModuleContext

The context is what a Module gets from the agent. One context per Module, passed to its constructor.

* `moduleId()` is the id of the Module.

* `config()` is the read-only configuration, a `ModuleConfig`, described below.

* `agentAttrs()` is a read-only map of the attributes that describe this agent: the entries `agent.attrs.*` of the
  configuration (without the prefix), plus `process.pid` and `host.name`, which are always present. It is built at each
  start.

* `spy()`, `tracer()` and `jmx()` are the DSL libraries: see [Instrumentation](instrument.md) and
  [Zabbix Keys and JMX](zabbix.md). For an Extension Module `spy()` returns a Spy that guards the processors, see
  [Policy Check and Protections](policy.md).

* `dyn()` gives safe access to members of application objects: see [Calling Application Objects](appobjects.md).

* `log()` is the Module's `ModuleLog`.

* `require(Class)` returns another Module, creating it first (and, depth first, what it requires) when it does not
  exist yet. Call it from the constructor to depend on a Module. It throws `ModuleException` when the Module is
  unknown, failed to start or is part of a dependency cycle. The class is matched with the catalog entries by name,
  so `require` does not load it before the factory runs.

* `onStop(AutoCloseable)` registers an action to run when the Module stops. Actions run in reverse order of
  registration, after `stop()`. An action that throws is logged and the others still run. A null action is a
  `NullPointerException`.

* `schedule(task, intervalMillis, delayMillis)` runs a task at a fixed rate on a shared scheduler thread of the
  agent, and returns a `TaskHandle`. The task is cancelled when the Module stops. Use it instead of creating a thread
  or a timer: the Policy Check refuses `new Thread`, `Executors` and `Timer`. The scheduler thread (collector cycles,
  and so `onCollect` observers, run on it too) has a null context class loader: code that needs one must not take it
  from `Thread.getContextClassLoader()`.

`TaskHandle` has `cancel()`, which stops further runs without interrupting a run in progress and is harmless when
repeated, and `isCancelled()`.

### ModuleConfig

`ModuleConfig` is a view of the configuration of the agent. It never changes it. Every getter takes a default, which is returned when the key is missing; a value that does not parse as
the requested type is reported in the agent log and also gives the default. Values are trimmed.

* `has(key)` is true when the key has a non-blank value.

* `string(key, def)`, `bool(key, def)`, `intValue(key, def)`, `longValue(key, def)`: the value as a `String`,
  a boolean (`yes` or `true`, `no` or `false`, in any case), an `int` and a `long`.

* `kilo(key, def)` is a `long` where the suffix `k`, `m`, `g` or `t` (in any case) multiplies by 1024, 1024 squared,
  cubed or to the fourth.

* `list(key, def...)` is the comma separated value as a list of trimmed, non-empty items, or the defaults in
  order; `set(key)` is the same as a set and is empty when the key is missing.

* `map(prefix)` is every entry whose key starts with `prefix` and a dot, keyed by the rest of the key.

* `matcher(includesKey, excludesKey)` builds a `Predicate<String>` from two list keys. An item that starts with `~`
  is a regular expression, any other item must equal the string. An exclude wins over an include, and when there are
  no includes everything that is not excluded matches.

* `obsolete(key, hint)` declares a key that no longer has any effect: when the configuration has it, the agent logs
  one WARN per key and agent start. See [Instrumentation](instrument.md).

A Module reads its own keys with its own defaults. Choose key names that start with the Extension id, so that they do not clash with the keys of
the agent or of other Extensions.

### ModuleLog

`ModuleLog` is the Module's log: `debug`, `info`, `warn` and `error`, each with a message and arguments, and
`isDebugEnabled()`. Messages go to the agent's own log, so a Module never uses the logging library of the application.
The message is a format string with `{}` placeholders filled from the arguments. When the last argument is a
`Throwable` it is not used for formatting: its stack trace is logged with the message. Debug messages follow the level
of the logger `com.jitlogic.zorka.mod.<Module id>` (key `log.com.jitlogic.zorka.mod.<Module id> = DEBUG`), so debug
logging can be turned on per Module; that logger does not filter `info`, `warn` and `error`.

## Lifecycle

* The agent creates a Module on first need and creates it once per Module Registry. A Module that failed is not
  created again until the next start or reload.

* The agent stops all Modules in reverse order of creation, so a Module stops before the Modules it required. For
  each Module it calls `stop()` and then the `onStop` actions, last registered first. Errors are logged and the
  rest still run.

* On reload (`zorka.reload[]` or the `reload()` operation of `ZorkaControl`, see
  [Packaging and Deployment](packaging.md)) the agent stops the Modules, reads `extensions` and the configuration
  again, builds a new Module Registry, creates the Modules of `modules` and probes the classes the application has
  already loaded, so the Module Triggers that match them fire again. Spy definitions of the old Modules are removed
  and instrumented classes are retransformed.

* A tripped Extension stops all its Modules at once (see [Policy Check and Protections](policy.md)).

* When the agent shuts down, all Modules stop as on reload.

## ModuleException and ApiVersion

`ModuleException` is the unchecked exception the agent throws to a Module that asks for something it cannot have:
`require` of an unknown or failed Module or of a Module that is part of a cycle. It has a message constructor and a
message-and-cause constructor.

`ApiVersion` holds the version of the Extension API of the running agent: the constants `MAJOR` and `MINOR` and
`string()`, which gives `"MAJOR.MINOR"`, for example `1.2`. The manifest entry `Zorka-Api-Version` of an Extension
says which version it was built against. The major version changes when the API changes incompatibly, the minor
version grows when types or members are added. The agent loads an Extension whose major version equals its own and
whose minor version is not higher than its own.
