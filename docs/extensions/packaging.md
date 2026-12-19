---
layout: docs
title: "Packaging and Deployment"
short: "Packaging"
comment: "manifest, bundled libraries, deployment and diagnostics"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 90
---

An Extension is one jar. This page describes what goes into it, how the agent finds and loads it, and how to see
what the agent made of it.

## The manifest

The agent identifies an Extension jar by four entries in the main section of its manifest. All four are required; a
jar with a missing or malformed entry is refused, and the agent logs the reason.

* `Zorka-Extension-Id`: the id of the Extension: lower case letters, digits and hyphens, starting with a letter or
  digit (`sample`, `my-company-sql`). The id is what an administrator writes in `extensions`, the prefix of the
  Extension's Module ids (`<id>/...`) and of its Zabbix Keys (`<id>....`), and the key of its configuration
  `ext.<id>.policy`. See [Modules and Catalogs](modules.md). A jar without this entry is not an Extension and is
  ignored.

* `Zorka-Extension-Version`: the version of the Extension, any non-blank text. It is shown in the diagnostics.

* `Zorka-Extension-Catalog`: the name of the Module Catalog class. The class must implement `ModuleCatalog`, be
  public and not abstract, and have a public constructor without arguments. The agent loads it through the
  Extension's class loader, with no `ServiceLoader`.

* `Zorka-Api-Version`: the version of the Extension API the Extension was built against, `MAJOR.MINOR`, for example
  `1.0`. The agent loads an Extension whose major version equals the agent's and whose minor version is not higher
  than the agent's (`ApiVersion.MAJOR`, `ApiVersion.MINOR`). Otherwise it refuses the jar with a reason such as
  `incompatible Zorka-Api-Version 2.0 (agent API 1.1)`. An Extension that uses only types of an older minor version
  therefore keeps working on newer agents of the same major version.

Only one jar in the directory may carry a given id; with two, the Extension is refused (`duplicate Zorka-Extension-Id`).

The sample sets the entries in its POM, with the Maven jar plugin:

File `agent/zorka-ext-sample/pom.xml`:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-jar-plugin</artifactId>
    <version>${jar.plugin.version}</version>
    <configuration>
        <archive>
            <manifestEntries>
                <Zorka-Extension-Id>sample</Zorka-Extension-Id>
                <Zorka-Extension-Version>${project.version}</Zorka-Extension-Version>
                <Zorka-Extension-Catalog>com.jitlogic.zorka.ext.sample.SampleCatalog</Zorka-Extension-Catalog>
                <Zorka-Api-Version>1.0</Zorka-Api-Version>
            </manifestEntries>
        </archive>
    </configuration>
</plugin>
```

The `zorka-api` dependency is `provided` (see [Getting Started](start.md)), so the jar holds your classes and nothing
of the agent's.

## Bundled libraries

An Extension may use libraries (a JSON parser, a client library). Put them into the Extension jar, for example with
the Maven shade or assembly plugin: the loader reads only the Extension jar, and the classes of a library are then
the classes of the Extension.

* The Policy Check reads every class of the jar, bundled libraries included, so a library must pass it. A library
  that calls `Class.forName`, creates threads, or refers to classes outside the JDK and the Extension API is refused
  with the Extension. `ext-check` tells you before the agent does.

* A bundled library lives in the Extension's class loader, apart from the application's libraries. It cannot clash with
  the application's versions of the same library, and it cannot see them.

* The Extension jar must not link to other jars. A jar with a non-empty `Class-Path` entry in its manifest, or with a
  `META-INF/INDEX.LIST` entry, is refused (the reasons are `unsupported Class-Path '...'` and
  `unsupported META-INF/INDEX.LIST`). The refusal comes before the Policy Check, so `ext.<id>.policy = warn` does not
  let such a jar load. A blank `Class-Path` entry is fine. `ext-check` reports the reason as a violation and exits
  with 1. Shade the libraries into the Extension jar instead.

## Checking the jar

Run the Policy Check on the finished jar, in the build or by hand, with the agent jar of the version you target:

```sh
java -jar zorka.jar ext-check target/my-extension-1.0.jar
```

It exits with 0 when the jar passes, 1 when there are violations and 2 when the jar cannot be read. Details are in
[Policy Check and Protections](policy.md).

## Deployment and enablement

* Copy the jar to the Extension directory: `ext` under the agent home directory, or the directory set by the key
  `zorka.ext.dir` (use an absolute path). The agent considers the files whose names end with `.jar`.

* List the Extension's id in the key `extensions` in `zorka.properties`, a comma separated list:
  `extensions = sample`. Only the listed ids are loaded. The jars of other ids are logged and ignored, and so are jars
  without an id. The catalogs of the listed Extensions come after the agent's built-in catalog, in the order of the list.

* An Extension's Modules are created like the others: by Module Triggers in its catalog or by
  `auto.<prefix> = <Module id>` rules, which may name Extension Module ids (both only when `modules.auto` is on), or by
  the key `modules`.

* Optional keys: `ext.<id>.policy` (`strict`, the default, or `warn`) and `ext.error.limit` (default 100; 0 never
  trips an Extension). See [Policy Check and Protections](policy.md).

The administrator's side of these keys, the agent home directory and how the configuration is read are described in
[Getting Started](../install/common/start.md) of the installation guide. An Extension jar is not signed or verified,
so deploy only jars you trust.

## Diagnostics

* The Zabbix Key `zorka.extensions[]` and the attribute `Extensions` of the MBean
  `zorka:type=ZorkaControl,name=ZorkaControl` return a JSON array with one object per Extension listed in
  `extensions` (in that order): `id`, `version` (when known), `status`, `errors` (the errors of its Modules since the
  last start or reload), `configErrors` (refusals, refused entries and keys, failed Modules) and `reason` (when
  there is one). An id taken out of `extensions` leaves the array.

* The status is `loaded` (the catalog is loaded, its Modules can be created), `refused` (the jar was not loaded:
  missing from the directory, duplicated, with a bad manifest, an incompatible API version or Policy Check
  violations), `disabled` (the catalog could not be loaded) or `tripped` (see
  [Policy Check and Protections](policy.md)).

* The attribute `ModuleErrors` of the same MBean is a JSON object of the Module ids (built-in and Extension) that have
  errors, with their error counts.

* The agent's diagnostics counters `ConfigErrors` and `ExtErrors` (the MBean `zorka:type=ZorkaStats,name=Diagnostic`,
  unless `zorka.diagnostics.mbean` says otherwise) count configuration errors and the errors of Extension Modules.
  `ConfigErrors` starts again from 0 on each reload; `ExtErrors` is not reset on reload.

* The agent log has one line for each refusal, violation and failed Module, with the Extension id.

## Reload and restart

The agent reloads its configuration on `zorka.reload[]` (a Zabbix Key) or the operation `reload()` of `ZorkaControl`.

* A reload reads `extensions` again. An id that is newly listed is loaded, and an Extension that was refused is tried
  again. An id that is no longer listed is left out of `zorka.extensions[]`, and its Modules are stopped and not created
  again. An id that is listed again uses the class loader it already has.

* A reload recreates the Modules, resets the `errors` and `configErrors` of each Extension and `ConfigErrors`, and
  loads a tripped Extension again.

* A jar that has been loaded stays as it was until the JVM restarts. The agent loads a jar and creates its class loader
  once per JVM; a jar replaced on disk is not noticed, and neither is a catalog that failed to load. After you change
  the jar of an Extension, restart the application.
