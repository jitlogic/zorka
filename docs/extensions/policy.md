---
layout: docs
title: "Policy Check and Protections"
short: "Policy"
comment: "what an Extension may use, and what protects the application"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 70
---

An Extension runs inside the application. The agent protects the application from the accidents of an Extension
with four layers: a class loader that hides the agent's internals, the Policy Check that the jar must pass before any
of its classes is loaded, a guard around every processor, and a trip that switches off an Extension that keeps
failing. They are basic protection against mistakes. They are not a sandbox, and the last section lists what they do
not do.

## The Policy Check

The Policy Check reads the bytecode of every class in the Extension jar (including `META-INF/versions/**`, except
`module-info.class`) with ASM, before anything is loaded, and reports two kinds of violations:

* a call or a reference that is forbidden outright (`forbidden`);

* a reference to a class that is not accessible (`not allowed`).

A class that cannot be parsed is reported as `unreadable`. The check looks at every kind of reference in a class: the
superclass and interfaces, the types of fields and of method parameters and results, the exceptions a method declares
or catches, the owners and types of instructions (`new`, `checkcast`, `instanceof`, array creation, field and method
calls, class literals) and the handles and arguments of `invokedynamic` (lambdas and method references).

### Forbidden members

The Policy Check refuses a reference to any of these members, whatever the class that makes it. The references to a
member are those in the bytecode: the class named as the owner of the field or method that is called.

* `java.lang.Class.forName`;

* every member of `java.lang.ClassLoader`, `java.security.SecureClassLoader` and `java.net.URLClassLoader`, including
  their constructors (so a subclass of a class loader is refused too);

* `java.lang.Thread.setContextClassLoader`, the constructors of `java.lang.Thread` (so `new Thread` and a subclass of
  `Thread` are refused) and `java.lang.Thread.start`;

* every member of `java.util.concurrent.Executors` and of `java.util.Timer`;

* `java.lang.System.exit`;

* `java.lang.Runtime.halt`, `java.lang.Runtime.exec` and `java.lang.Runtime.addShutdownHook`;

* `setAccessible` of any class in the package `java.lang.reflect` (`AccessibleObject`, `Field`, `Method`,
  `Constructor`);

* any reference to the class `sun.misc.Unsafe`;

* any reference to a class in the package `java.lang.instrument`.

Everything else of the JDK is allowed, for example the other members of `Class`, `Thread` and `Runtime`.

### Accessible classes

Any other class that a class of the Extension references must be one of these. The allowlist is the same for the Policy
Check and for the Extension's class loader.

* JDK classes, the classes whose names start with one of these prefixes:
  * `java.`
  * `javax.annotation.processing.`, `javax.crypto.`, `javax.lang.model.`, `javax.management.`, `javax.naming.`,
    `javax.net.`, `javax.script.`, `javax.security.auth.`, `javax.security.cert.`, `javax.security.sasl.`,
    `javax.sql.`, `javax.tools.`, `javax.transaction.xa.`, `javax.xml.catalog.`, `javax.xml.crypto.`,
    `javax.xml.datatype.`, `javax.xml.namespace.`, `javax.xml.parsers.`, `javax.xml.stream.`, `javax.xml.transform.`,
    `javax.xml.validation.`, `javax.xml.xpath.`
  * `org.ietf.jgss.`, `org.w3c.dom.`, `org.xml.sax.`

* the Extension API: the classes whose names start with `com.jitlogic.zorka.api.`;

* the classes of the Extension jar itself, including the libraries it bundles (see
  [Packaging and Deployment](packaging.md)): every class that the check could parse.

No other class is accessible. A reference to a class of the agent (`com.jitlogic.zorka.core`, the relocated libraries
of the agent), to the application (`javax.servlet`, `org.apache.catalina`) or to a JDK-internal package (`sun.*`,
`jdk.*`) is `not allowed`. Calls on application objects go through `Dyn`, see
[Calling Application Objects](appobjects.md).

### Strict and warn

The key `ext.<id>.policy` of the agent configuration sets what the agent does with the violations of the Extension with
that id. Its value is `strict` (the default) or `warn`; any other value is a warning and means `strict`.

* `strict`: the agent logs every violation at level ERROR and refuses the Extension. Its status is `refused`, with the
  reason `<n> policy violation(s)`, and the refusal counts as a configuration error. No class of the jar is loaded.

* `warn`: the agent logs every violation at level WARN, at each start, and loads the Extension anyway. The class
  loader below still hides what is not accessible, so a reference to such a class fails when the class is linked.
  Use `warn` to try an Extension that has a violation you have judged harmless, not as a way to ship one.

The policy setting applies only to the violations of the Policy Check. A jar that is refused for its manifest is refused
under `warn` too: a missing or malformed attribute, an incompatible API version, a non-empty `Class-Path` or a
`META-INF/INDEX.LIST` (see [Packaging and Deployment](packaging.md#bundled-libraries)).

### ext-check

The command `java -jar zorka.jar ext-check <jar>` runs the Policy Check on a jar and prints the result, so a jar can be
checked at build time. It also refuses a non-empty `Class-Path` and a `META-INF/INDEX.LIST`, as the loader does. The
testkit has the Policy Check of the classes only: `ExtensionTestKit.policy` and `ExtensionTestKit.assertPolicy` (see
[Testing with zorka-ext-testkit](testing.md)). `ExtensionTestKit.forJar` shows a manifest refusal in
`extension().status()`.

For a jar that passes, it prints one line and exits with 0:

```
ext-check: sample.jar: OK
```

For a jar with violations it prints one line for each violation, sorted by class, location and line, then the number
of violations, and exits with 1:

```
com.jitlogic.zorka.ext.sample.it.ExitingProcessor method process(Ljava/util/Map;)Ljava/util/Map; line 15: forbidden java.lang.System.exit
ext-check: sample-exiting.jar: 1 violation(s)
```

A line is the class, the location (`<header>` for the class declaration, `field <name>`, or `method <name><descriptor>`),
the line number when known, the kind (`forbidden`, `not allowed`, `unreadable`) and the target. A refused manifest is
printed first, before the class violations, as a line of its own: `unsupported Class-Path '...'` or
`unsupported META-INF/INDEX.LIST`. It counts as one violation, so the exit code is 1 for it too. The exit code is 2
when the command line is wrong or the jar does not exist or cannot be read.

## The Extension class loader

Each enabled Extension has its own class loader. It reads the Extension jar, and its parent is a filtering loader that
delegates only these class names:

* the JDK classes, the names with the prefixes listed under Accessible classes, to the platform class loader (the
  extension class loader on Java 8);

* the classes whose names start with `com.jitlogic.zorka.api.`, to the loader of the Extension API.

Any other class name is a `ClassNotFoundException`. In particular the classes of the agent's core and its relocated
libraries, and the classes of the application, are not visible to an Extension. The parent has no resources. So the
class loader and the Policy Check agree: a class the check allows is a class the loader can find, and one it refuses
cannot be loaded.

## Protections at run time

* **Processor guard.** The agent wraps every processor of a spy definition of an Extension Module (the top level of
  every stage; a `subchain` is covered by its outer guard) so that an exception never reaches the application. A
  processor that throws any `Throwable` is counted as an error of the Module and of the Extension, and the record goes
  on unchanged. The same guard counts the exceptions of the Zabbix Key methods of the Extension and of the tasks it
  schedules with `ctx.schedule`, so an exception does not cancel the schedule of a task.

* **Trip.** Each error of an Extension counts. When the count reaches `ext.error.limit` (default 100; 0 means never
  trip) the Extension is tripped. The agent logs one ERROR with the last error, and from then on the processors of the
  Extension do nothing and pass the record on, its scheduled tasks do not run, its Zabbix Keys answer
  `ZBX_NOTSUPPORTED` (`extension <id> tripped`) and no Module of the Extension is created. The agent stops the Extension's
  Modules, on a thread of its own: `stop()` and the `onStop` actions run. The Extension stays tripped until reload
  or restart. On reload the counters are reset, the status goes back to `loaded` and the Modules are created again.

* **Per-Module failures.** A catalog or constructor failure disables that Module. A catalog that cannot be loaded or
  read disables the whole Extension (status `disabled`, with the reason). Both are logged and counted in the counter
  `CONFIG_ERRORS` and in the configuration errors of the Extension, and neither trips it. The first error of a Module is
  logged at level WARN with its stack trace, the later ones at DEBUG, so a failing Module cannot flood the log.

* **Counters and diagnostics.** The counter `ExtErrors` (`EXT_ERRORS`) counts the errors of all Extension Modules and is
  not reset on reload. The Zabbix Key `zorka.extensions[]` and the attribute `Extensions` of `ZorkaControl` give the
  errors and the status of every Extension, and the attribute `ModuleErrors` the error counts of the Modules that have
  any. See [Packaging and Deployment](packaging.md).

The Modules built into the agent are counted the same way, per Module, but are never tripped.

## Limits

Read these before trusting an Extension you did not write.

* There is no sandbox. An Extension runs with the permissions of the application, in the application's JVM. The Policy
  Check is a static check of references in the bytecode. It does not see what code does through reflection or
  through the JDK classes it may use, and it does not list every way to start a thread or to block one.

* There is no per-call time budget. A processor that loops or blocks holds the application thread it runs on, and
  the guard cannot interrupt it. The error budget counts only exceptions.

* There are no CPU or memory quotas.

* Processors run on application threads, on every call of an instrumented method. Keep them short and thread safe.

* Jars are not signed or verified. The agent loads the jars listed in `extensions` from `zorka.ext.dir`; whoever can
  write to that directory and to the configuration controls what runs in the application.

* A changed jar needs a restart. The agent loads a jar and creates its class loader once per JVM; reload recreates the
  Modules but does not read the jar again. A jar replaced on disk is not noticed.

Only the Extensions whose ids are listed in `extensions` are loaded; the rest of the jars in the directory are logged
and ignored.
