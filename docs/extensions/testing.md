---
layout: docs
title: "Testing with zorka-ext-testkit"
short: "Testing"
comment: "run Modules in a unit test, without an application server"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 80
---

`zorka-ext-testkit` runs the Modules of an Extension against a real agent core, without bytecode instrumentation and
without an application server. The Module Registry, the Module Triggers, the processor guard and the trip, the Zabbix
Keys and the Policy Check are the agent's own, so a test sees what the agent would do. The kit uses no test
framework: its class `ExtensionTestKit` works with JUnit, TestNG or plain `main` methods.

## Maven

Add the kit in `test` scope, next to the test framework (the sample uses JUnit 4):

File `agent/zorka-ext-sample/pom.xml`:

```xml
<dependency>
    <groupId>com.jitlogic.zorka</groupId>
    <artifactId>zorka-ext-testkit</artifactId>
    <version>${project.version}</version>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>junit</groupId>
    <artifactId>junit</artifactId>
    <version>${junit.version}</version>
    <scope>test</scope>
</dependency>
```

The kit brings the agent's core classes onto the test class path, but only there: the Extension jar still has just
the `provided` dependency on `zorka-api` (see [Getting Started](start.md)). The sample runs its unit tests, named
`*UnitTest`, in the Maven `test` phase through the surefire plugin, and its integration test `SampleExtensionIT` after
the jar is packaged, through failsafe.

## What the kit runs

`ExtensionTestKit.forCatalog(id, catalog)` makes a kit for a catalog on the class path: the catalog is attached as the
Extension `id`, without a jar, a class loader or a Policy Check. `ExtensionTestKit.forJar(file)` makes a kit for a
built jar: the jar is copied to a temporary Extension directory and loaded through the real loader, with the Policy
Check, as the agent would. A jar that the loader refuses does not make `start()` fail: look at
`kit.extension().status()`.

* `config(key, value)` sets a configuration key before `start()`, for example `config("ext.error.limit", "2")`.

* `start()` builds and starts an agent with the local tracer on, with no Module listed, and Zabbix, HTTP, outputs and
  the diagnostics MBean off. `stop()` and `close()` stop it: the Module Registry stops the Modules in reverse order of
  creation and runs their stop hooks.

* `trigger(className)` probes a class name as the agent does when the application loads that class, and returns the
  ids of the Modules it created. `module(id)` returns a Module, creating it first.

* `spyDefinitions()` lists the names of the registered spy definitions, and `matches(sdef, className, method)` tells
  whether a definition would instrument a method, by class name and method name only.

* `run(sdef, stage, record)` runs the processors of one stage (`Stage.ENTER`, `RETURN`, `ERROR` or `SUBMIT`) of a
  definition on a record map, as the agent does when an instrumented method runs: on the calling thread, in order,
  stopping at a processor that returns `null`, with the production guard around the processors of an Extension and
  inside a synthetic trace, so the processors of the tracer work. It returns the final record, or `null` when a
  processor stopped the chain. The attributes the trace got are in `traceAttrs()`. A run that trips the Extension
  returns after the Extension's Modules have stopped.

* `zabbix(query)` answers a Zabbix request such as `sample.requests[]` with the agent's key dispatcher and returns the
  text, or `ZBX_NOTSUPPORTED`.

* `extension()` returns the Extension under test: its status, its error counts and its class loader.

* `logLines()` returns what the Modules logged through `ctx.log()`, one line each: `<LEVEL> <Module id>: <message>`.

* The static `policy(jarOrClassesDir)` returns the violations of the Policy Check for a jar or a directory of class
  files, and `assertPolicy(jarOrClassesDir)` throws an `AssertionError` listing them.

The agent core keeps static state, so run one started kit at a time in a JVM, and close it when the test ends (an
`@After` method, or try-with-resources). Do not run test classes that start kits in parallel in one JVM.

## Examples from the sample

The sample's unit test starts a kit for its catalog; `started` is a small helper that sets configuration and starts it:

File `agent/zorka-ext-sample/src/test/java/com/jitlogic/zorka/ext/sample/TomcatSampleModuleUnitTest.java`:

```java
    private ExtensionTestKit started(String... config) {
        kit = ExtensionTestKit.forCatalog("sample", new SampleCatalog());
        for (int i = 0; i + 1 < config.length; i += 2) {
            kit.config(config[i], config[i + 1]);
        }
        return kit.start();
    }
```

The Policy Check on the compiled classes, and the Module Trigger:

File `agent/zorka-ext-sample/src/test/java/com/jitlogic/zorka/ext/sample/TomcatSampleModuleUnitTest.java`:

```java
    @Test
    public void classesPassThePolicyCheck() {
        ExtensionTestKit.assertPolicy(new File("target/classes"));
    }

    @Test
    public void tomcatClassTriggersTheModule() {
        started();
        assertEquals(Collections.singletonList("sample/tomcat"), kit.trigger(HOST_VALVE));
        assertEquals(Collections.singletonList("SAMPLE_TOMCAT"), kit.spyDefinitions());
    }
```

The matcher of the spy definition, which selects `invoke` of one class and nothing else:

File `agent/zorka-ext-sample/src/test/java/com/jitlogic/zorka/ext/sample/TomcatSampleModuleUnitTest.java`:

```java
        // ...
        kit.module("sample/tomcat");
        assertTrue(kit.matches("SAMPLE_TOMCAT", HOST_VALVE, "invoke"));
        assertFalse(kit.matches("SAMPLE_TOMCAT", HOST_VALVE, "event"));
        assertFalse(kit.matches("SAMPLE_TOMCAT", "org.apache.catalina.core.StandardEngineValve", "invoke"));
```

The processor chain on a record map, with a stand-in `FakeRequest` for the Tomcat request (a public class with the two
methods of `SampleRequest` that does not implement it, as a class of the application never does), and the Zabbix Key:

File `agent/zorka-ext-sample/src/test/java/com/jitlogic/zorka/ext/sample/TomcatSampleModuleUnitTest.java`:

```java
        // ...
        kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec(new FakeRequest("GET", "/hello")));

        assertEquals(Collections.singletonMap("sample.request", (Object) "GET /hello"), kit.traceAttrs());
        assertEquals("1", kit.zabbix("sample.requests[]"));
```

A failing processor, the trip and the stop hook. The configuration key `ext.error.limit` is set to 2 so that the
second error trips the Extension; its keys then answer `ZBX_NOTSUPPORTED` and the Module's stop hook has run:

File `agent/zorka-ext-sample/src/test/java/com/jitlogic/zorka/ext/sample/TomcatSampleModuleUnitTest.java`:

```java
        // ...
        started("ext.error.limit", "2");
        kit.module("sample/tomcat");

        kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec(FakeRequest.failing()));
        assertEquals(ExtensionStatus.LOADED, kit.extension().status());
        assertEquals("a failed request is not counted", "0", kit.zabbix("sample.requests[]"));

        kit.run("SAMPLE_TOMCAT", Stage.ENTER, rec(FakeRequest.failing()));

        assertEquals(ExtensionStatus.TRIPPED, kit.extension().status());
        assertEquals("ZBX_NOTSUPPORTED", kit.zabbix("sample.requests[]"));
        assertTrue(kit.logLines().toString(), kit.logLines().contains("INFO sample/tomcat: stopped after 0 requests"));
```

`ExtensionStatus` is a class of the agent core, which the kit brings onto the test class path.

## Testing the jar

`forCatalog` tests the classes of your project as they are on the class path. To test the jar the agent will load, with
its own class loader and the Policy Check, build it first and use `forJar` in an integration test that runs after the
`package` phase. The sample does so, with the path of the jar passed by failsafe:

File `agent/zorka-ext-sample/src/test/java/com/jitlogic/zorka/ext/sample/SampleExtensionIT.java`:

```java
        // ...
        try (ExtensionTestKit kit = ExtensionTestKit.forJar(sampleJar()).start()) {
            assertEquals(kit.extension().reason(), ExtensionStatus.LOADED, kit.extension().status());
            assertEquals("sample", kit.extension().id());

            assertEquals(Collections.singletonList("sample/tomcat"),
                    kit.trigger("org.apache.catalina.core.StandardHostValve"));
            AgentModule module = kit.module("sample/tomcat");
            assertSame(kit.extension().classLoader(), module.getClass().getClassLoader());
            // ...
```

The `LOADED` check on the real jar proves that the jar you ship passes the Policy Check, bundled libraries included.
Another test in the same class builds a copy of the jar with a class that calls `System.exit` and checks that the kit's
Extension is `refused` and that `ext-check` exits with 1: that proves the check rejects violations. Keep both for any
Extension whose build bundles libraries.

For tests of class loading safety, see [Class Loading Safety](classloading.md).
