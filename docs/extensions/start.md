---
layout: docs
title: "Getting Started"
short: "Start"
comment: "from an empty project to a running Extension"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 10
---

An Extension is a jar that adds Modules to the agent. This page builds the smallest useful one along
`agent/zorka-ext-sample` in the Zorka source tree: an Extension with id `sample` that adds the attribute
`sample.request` (for example `GET /hello`) to the Span of every request Apache Tomcat serves and counts the
requests in the Zabbix Key `sample.requests`. Every code block below is an excerpt of a file of the sample; the line
above the block names the file. The reference pages go deeper: [Modules and Catalogs](modules.md),
[Instrumentation](instrument.md), [Calling Application Objects](appobjects.md), [Zabbix Keys and JMX](zabbix.md),
[Class Loading Safety](classloading.md), [Policy Check and Protections](policy.md),
[Testing with zorka-ext-testkit](testing.md) and [Packaging and Deployment](packaging.md).

An Extension is written in Java and needs only a JDK and Maven. It is compiled code: the agent loads a jar, never
source.

## The project

An Extension compiles against `zorka-api`, the Extension API, and nothing else of the agent. The agent already has
those classes, so the dependency has scope `provided` and the jar holds the Extension's own classes only. The sample
adds `zorka-ext-testkit` and JUnit in `test` scope (see [Testing](testing.md)).

File `agent/zorka-ext-sample/pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.jitlogic.zorka</groupId>
        <artifactId>zorka-api</artifactId>
        <version>${project.version}</version>
        <scope>provided</scope>
    </dependency>
    <dependency>
        <groupId>com.jitlogic.zorka</groupId>
        <artifactId>zorka-ext-testkit</artifactId>
        <version>${project.version}</version>
        <scope>test</scope>
    </dependency>
    <!-- ... -->
</dependencies>
```

The sample is built inside the agent's source tree, so `${project.version}` is the version of the agent. In a
project of your own, use the version of the agent you build for.

The agent finds the Extension through four entries of the jar manifest, which the sample's POM writes with the Maven
jar plugin:

File `agent/zorka-ext-sample/pom.xml`:

```xml
<manifestEntries>
    <Zorka-Extension-Id>sample</Zorka-Extension-Id>
    <Zorka-Extension-Version>${project.version}</Zorka-Extension-Version>
    <Zorka-Extension-Catalog>com.jitlogic.zorka.ext.sample.SampleCatalog</Zorka-Extension-Catalog>
    <Zorka-Api-Version>1.0</Zorka-Api-Version>
</manifestEntries>
```

The id `sample` is the name administrators put in the agent configuration to enable the Extension, and the prefix of
everything the Extension adds: its Module ids start with `sample/` and its Zabbix Keys with `sample.`. The manifest
is described in [Packaging and Deployment](packaging.md).

## The Module Catalog

The class named by `Zorka-Extension-Catalog` is a Module Catalog: a list of the Modules the Extension offers. Each
entry has a Module id, the name of the Module class, a factory and Module Triggers. A Module Trigger is a class name
prefix: the first time the application loads a class whose name starts with it, the agent creates the Module.

File `agent/zorka-ext-sample/src/main/java/com/jitlogic/zorka/ext/sample/SampleCatalog.java`:

```java
public class SampleCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return ModuleCatalog.of(
                ModuleCatalog.entry("sample/tomcat", "com.jitlogic.zorka.ext.sample.TomcatSampleModule",
                        ctx -> new TomcatSampleModule(ctx), "org.apache.catalina.core.")).entries();
    }
}
```

The factory is the lambda `ctx -> new TomcatSampleModule(ctx)`, never the method reference
`TomcatSampleModule::new`: the lambda loads the Module class only when the Module is created, so listing a Module in
a catalog never loads the classes it needs. The same reason is why the catalog gives the Module class as a string.

## The Module

A Module extends `AgentModule` and does all its setup in the constructor. This one registers a Spy definition: it
instruments `StandardHostValve.invoke`, fetches the first argument of the method (the request) into the record
field `REQ`, runs a processor written as a lambda, and then the tracer's `attr` processor attaches the record field
`SAMPLE` to the current trace as the attribute `sample.request`.

File `agent/zorka-ext-sample/src/main/java/com/jitlogic/zorka/ext/sample/TomcatSampleModule.java`:

```java
public class TomcatSampleModule extends AgentModule {

    private final AtomicLong requests = new AtomicLong();

    public TomcatSampleModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        final Dyn dyn = ctx.dyn();

        // A lambda is a processor. It sees the request only through SampleRequest (no servlet or Tomcat classes).
        SpyProcessor describe = rec -> {
            SampleRequest req = dyn.as(SampleRequest.class, rec.get("REQ"));
            if (req != null) {
                rec.put("SAMPLE", req.getMethod() + " " + req.getRequestURI());
                requests.incrementAndGet();
            }
            return rec;
        };

        spy.add(spy.instrument("SAMPLE_TOMCAT")
                .include(spy.byMethod("org.apache.catalina.core.StandardHostValve", "invoke"))
                .onEnter(spy.fetchArg("REQ", 1), describe, ctx.tracer().attr("sample.request", "SAMPLE")));

        ctx.onStop(() -> ctx.log().info("stopped after {} requests", requests.get()));
    }
    // ...
}
```

Four things to notice:

* The constructor names Tomcat classes only in strings (`"org.apache.catalina.core.StandardHostValve"`). The
  Extension does not link against Tomcat, and the constructor runs in the middle of a class load, so it must not load
  application classes. [Class Loading Safety](classloading.md) lists the rules.

* The processor reaches the request through `SampleRequest`, a small interface of the two methods it needs, and
  `Dyn.as` (see [Calling Application Objects](appobjects.md)).

* `ctx.onStop(...)` registers an action that runs when the Module stops, on reload or when the agent shuts down.

* `spy.add(...)` registers the definition; a definition that is not added instruments nothing.

File `agent/zorka-ext-sample/src/main/java/com/jitlogic/zorka/ext/sample/SampleRequest.java`:

```java
public interface SampleRequest {

    String getMethod();

    String getRequestURI();
}
```

The Zabbix Key is a public method of the Module with an annotation:

File `agent/zorka-ext-sample/src/main/java/com/jitlogic/zorka/ext/sample/TomcatSampleModule.java`:

```java
    /** @return the number of requests seen since this Module was created */
    @ZabbixKey("sample.requests")
    public long requests() {
        return requests.get();
    }
```

## Build and check

Build the jar with Maven. The sample is built with the rest of the agent from the root of the source tree:

```sh
./mvnw -q -pl agent/zorka-ext-sample,agent/zorka-agent -am package -DskipTests
```

Then run the Policy Check on the jar with the agent jar (`zorka.jar` in a distribution; the file name differs in the
build directory):

```sh
java -jar agent/zorka-agent/target/zorka-agent-3.0.0-SNAPSHOT.jar ext-check agent/zorka-ext-sample/target/zorka-ext-sample-3.0.0-SNAPSHOT.jar
```

For the sample it prints `ext-check: <jar>: OK` and exits with 0. For a jar with violations it prints one line per
violation and exits with 1. The agent runs the same check when it loads the Extension and by default refuses a jar
that fails it, so run `ext-check` after every change; see [Policy Check and Protections](policy.md).

## Deploy and enable

Copy the jar to the Extension directory, `ext` under the agent home directory unless the key `zorka.ext.dir`
says otherwise, and list the Extension id in `zorka.properties`. Only listed ids are loaded; other jars in the
directory are logged and ignored.

```
extensions = sample
```

The Module is created by its Module Trigger when the application loads a class under
`org.apache.catalina.core.`. The attribute is added to the trace that the agent's built-in Module for Tomcat begins,
so the tracer must be on. The administrator side of these keys (the agent home directory, `zorka.properties`,
reload) is in [Getting Started](../install/common/start.md) of the installation guide.

## Check that it runs

After the agent has started, ask for the Zabbix Key `zorka.extensions[]`. It answers a JSON array with one object
per Extension: its id, version, status (`loaded`, `refused`, `tripped` or `disabled`), error counts and, when there
is one, the reason. For the sample:

```
[{"id":"sample","version":"3.0.0-SNAPSHOT","status":"loaded","errors":0,"configErrors":0}]
```

The same JSON is the attribute `Extensions` of the MBean `zorka:type=ZorkaControl,name=ZorkaControl`. An Extension that is
`refused` or `disabled` has a `reason`, and the agent log has the details.

Send a request to the application. The Span of the request has the attribute `sample.request` with the method and
the URI, for example `GET /hello`, and the Zabbix Key `sample.requests[]` counts the requests since the Module was
created.

## Where to go next

* [Modules and Catalogs](modules.md) - the context a Module gets, Module ids, namespacing and lifecycle.

* [Instrumentation](instrument.md) - the Spy and tracer DSL.

* [Testing with zorka-ext-testkit](testing.md) - run the Module in a unit test, without an application server.

* [Packaging and Deployment](packaging.md) - manifest, bundled libraries, diagnostics.
