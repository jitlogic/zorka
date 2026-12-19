---
layout: docs
title: "Class Loading Safety"
short: "Class loading"
comment: "rules that keep Modules out of the application's class loading"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 60
---

The agent never loads application classes or their dependencies while it initializes, and never changes the order in
which the application loads its classes. For example, the classes of a JDBC driver load only when the application asks
for them. The rules below keep Extensions to the same contract. They matter because of how Modules start:

* A Module Trigger fires inside `SpyClassTransformer.transform()`, which the JVM calls while the application loads a
  class. The factory and the constructor of the Module run in the middle of that class load, on the application
  thread, under the lock of the Module Registry.

* A class load that the Module causes at that moment can end in `ClassCircularityError`, in a deadlock, or in classes
  loaded earlier than the agent could instrument them. These are failures of the application, not of the Extension,
  and they are hard to find.

Keep the constructor short, do not wait in it for another thread or an external resource, and follow the rules.

## The rules

* Module constructors, catalogs, factories and static initializers use application class names only as strings.
  The names go into matchers (`spy.byMethod("org.apache.catalina.core.StandardHostValve", "invoke")`) and Module
  Trigger prefixes. They never use `Class.forName`, `ClassLoader.loadClass`, class literals of application types
  (`Request.class`) or reflection (looking up methods, fields or classes, calling them).

* Helper code that runs later, in processors and Zabbix Key methods, touches only objects the application handed to
  an instrumented method, which arrive in the record. It reaches them through `Dyn`, declarative paths and `AttrCopy`
  and never looks a class up by name. See [Calling Application Objects](appobjects.md).

* A constructor does not call library code that loads classes as a side effect, such as `ServiceLoader`, the
  enumeration of JDBC drivers with `DriverManager.getDrivers()` or `Class.forName` inside a library. A Module that
  needs another Module obtains it with `ctx.require(...)`, which is resolved by name from the catalog.

* The Extension does not link against application classes in any way: no class of the application as a field type,
  parameter type, superclass, cast, `instanceof` or exception type. Declare the few methods you need as an interface
  of your own and use `Dyn.as`, as the sample does with `SampleRequest`.

* Define Module classes so that the catalog can name them without loading: the factory is the lambda
  `ctx -> new X(ctx)` and not `X::new`, so `X` loads when the Module is created and not when the catalog is built.
  See [Modules and Catalogs](modules.md).

## What the agent enforces and what it does not

The Policy Check ([Policy Check and Protections](policy.md)) enforces part of these rules at load time:

* Every reference to a class outside the JDK, the Extension API and the Extension's own classes is refused. A class
  literal of an application type, a cast to one or a field of its type cannot pass.

* `Class.forName` and every member of `ClassLoader` (and of `SecureClassLoader` and `URLClassLoader`) are refused.

It does not enforce the rest. Reflection through the JDK (`Class.getMethod`, `Method.invoke` and similar),
`ServiceLoader` and library calls that load classes pass the Policy Check. They are against the rules above, and the
Extension author has to avoid them and to test for them. Neither does the agent notice a class load that a Module
causes: it shows up as a failure of the application.

## Testing it

The agent's own Modules are tested for this rule, and the same techniques work for an Extension.

* Run the Policy Check on the compiled classes in a unit test: `ExtensionTestKit.assertPolicy(new File("target/classes"))`
  fails with every violation listed (see [Testing with zorka-ext-testkit](testing.md)).

* Construct every Module of the catalog in a test, with no application class on the test class path. With
  `ExtensionTestKit` call `kit.module(id)` for every Module id and `kit.trigger(className)` with a class name of the
  application, and check that nothing throws and that `kit.extension().configErrors()` is 0. A Module that tries to
  load an application class fails here (with `ClassNotFoundException`, `NoClassDefFoundError` or a failed Module),
  because the class is not there. Do not put the
  application's libraries on the test class path of the Extension: that would hide the problem.

* Record the class loads. The permanent tests of the agent's instrumentation Modules
  (`ClassLoadingSafetyUnitTest` in `agent/zorka-instrument`) construct every Module of a catalog, with the tracer on
  and off, inside a recording class loader (`RecordingClassLoader`): its parent is the bootstrap loader, it defines the
  agent classes itself, and it fails every request for any other class and writes the name down. The test passes when
  the list of recorded names is empty. Another test uses the helper `ClassLoadingCallScanner` to scan the compiled classes
  for `Class.forName`, `loadClass` and `MethodHandles.Lookup.findClass`. The same two checks fit an Extension: build
  such a loader on the Extension's class path and construct the catalog and the Modules inside it.
