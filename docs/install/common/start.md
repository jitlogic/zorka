---
layout: docs
title: "Getting Started"
short: "Start"
comment: "getting started"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 10
---
 
This section contains most basic information about agent installation and configuration.

## Agent directory layout

By convention zorka files reside in `<appserver-home>/zorka` directory which wil be refered as agent home directory.
It contains the following objects:

* `zorka.jar` - agent jar (all dependencies included);

* `zorka.properties` - main configuration file;

* `log/*` - log and trace files will be stored here;

* `templates/*` - Zabbix 7.0 templates (`templates/zabbix7/`) and a Grafana dashboard; this directory isn't used by agent itself
and can be safely removed after installation;

* `tuner/*` - [trace exclusion files](tracer.md) (`.ztx`), the agent writes its tuning results here;

* `ext/*` - Extension jars (see below); this directory is not created by the distribution: create it if you use
Extensions, or point `zorka.ext.dir` somewhere else;

* `COPYING`, `README.md`, `CHANGES.md` - license, readme and list of changes;


Agent is installed into application using `-javaagent:<path-to-zorka.jar>=<zorka-home-dir>` option. Home directory can
be passed as a part of `-javaagent:...` clause or as `-Dzorka.home.dir=<zorka-home-dir>` property.

For instructions specific to particular application servers, see links in Quickstarts section on the left.

### Java versions

The agent runs on Java 8 to 25. JDK 25 to 25.0.2 can lose the wake-up of a virtual thread (JDK-8369227), with or
without the agent: requests then hang. Use JDK 25.0.3 or later for applications that use virtual threads.


### Main configuration file (zorka.properties)

Most important configuration settings can be entered into `zorka.properties` file which is read at agent startup.
This file contains settings that are recognizable by the agent itself and by its Modules, and can also contain custom
settings that are used by Extensions. It also says which Modules should be created by the agent. In default
configuration Modules are created automatically based on names of loaded classes. There is also possibility to
create Modules manually at startup.


### Modules

A Module is a part of the agent that monitors one kind of application, server or library (or provides one agent
function, like the Zabbix listener). All Modules built into the agent are listed in [Built-in Modules](modules.md),
together with the options of each of them.

The following settings select Modules to be created:

* `modules = init` - comma separated list of Modules (by id) created at agent start, in this order; the default
`init` creates the base setup (Zabbix agent, JVM monitoring, tracer and metrics when they are enabled);

* `modules.auto = yes` - enables Module Triggers (see below);

A Module that needs other Modules creates them itself, so it is enough to name only the Module you want
(there is no `require` setting to configure).

An unknown Module id in `modules` is logged as a configuration error and skipped.

#### Automatic Module creation (Module Triggers)

When `modules.auto` is set to default value of `yes`, Modules are created automatically: every built-in Module has one
or more Module Triggers, that is class name prefixes. When the agent sees a class with such a prefix loading,
the Module is created and instruments the application. Default Module Triggers are built into agent. It is possible
to add new ones or override existing ones in `zorka.properties` file by adding the following setting:

```
auto.<package-prefix> = <module id>
```

For example:

```
auto.org.apache.tomcat = apache/tomcat
auto.com.mycompany.myapp = mycompany/myapp
```

The Module id must be an id of a built-in Module or a Module of a loaded Extension, otherwise the rule is logged as
a configuration error and ignored. The rule replaces default Module Triggers of the same prefix.


#### Manual Module creation (on agent initialization)

In order to disable automatic creation, set `modules.auto = no` and enter comma separated list of Modules in
`modules` setting. Do not remove `init` from the list, unless you really do not want Zabbix agent, JVM monitoring
and tracer:

    modules.auto = no
    modules = init, apache/tomcat, jdbc, ldap

This will create Modules responsible for base setup, apache tomcat, JDBC (SQL) and ldap client
connections. Modules needed by them (for example `http` or `tracer`) are created automatically. The `modules`
list can be also used with automatic creation enabled, for Modules that have no Module Trigger (for example
`servers/jbossejb`) or that should exist before their classes are loaded.


### Extensions

Extensions are jar files that add own Modules and Zabbix Keys to the agent (for example monitoring of an in-house
application). An Extension is loaded from the directory named by `zorka.ext.dir`, but only when its id is listed in
`extensions`; Extension jars of other ids are logged and ignored. Settings:

* `zorka.ext.dir` - directory scanned for Extension jars (default: `ext` in agent home
directory);

* `extensions = a, b` - comma separated ids of Extensions to load (default: none);

* `ext.<id>.policy = strict` - how violations of the Policy Check (static check of the Extension classes made before
anything is loaded) are handled for Extension `<id>`: with `strict` (default) the Extension is refused, with `warn`
it is loaded anyway and the violations are logged at every start;

* `ext.error.limit = 100` - number of errors after which an Extension is tripped; `0` means never;

An Extension jar can be checked beforehand with `java -jar zorka.jar ext-check <extension.jar>`.

Modules of Extensions have ids starting with the id of the Extension (`<extId>/...`) and can be used in `modules` and
`auto.<prefix>` settings like built-in ones.

When an Extension fails too often (the number of errors reaches `ext.error.limit`) it becomes tripped: its processors
stop doing anything, its Zabbix Keys return `ZBX_NOTSUPPORTED` and its stop hooks run; the application keeps
running. It stays tripped until the agent is reloaded or restarted. Zabbix Key `zorka.extensions[]` returns a JSON
array with id, version, status (loaded, refused, tripped or disabled) and error counts of Extensions; the total number
of Extension errors is also available in agent diagnostics (`EXT_ERRORS` counter).


### Substitution and templating in configuration file

It is possible to use environment variables, system properties or other zorka configuration properties in
`zorka.propeties` file. In order to do so, use the following substitution macros:

* `${$SOME_VAR}` - will be substitued with `SOME_VAR` environment variable;

* `${@some.property}` - will be substituted with `some.property` from java system properties;

* `${&some.setting}` - will refer to other setting in `zorka.properties`; note that those macros are resolved
when settings are used, so it is potentially possible to have circular reference between two or more settings
which will lead to errors;

In contrast to standard agent substitutions, agent will not walk down object tree using `.` as separator, so for 
example `@some.property` will be literally interpreted as `some.property` string from system properties, not
as `property` field from `some` object from system properties.   

As in standard substitutions, it is possible to set alternative references or default values using `|` and `:`
characters. For example: `${$SOME_VAR|$OTHER_VAR|@other.property|&zorka.setting:defval}` will try `SOME_VAR`
variable, `OTHER_VAR` variable if first is null, `other.property` variable if `OTHER_VAR` is null or `zorka.setting`
if `other.property` is not existent. Finally, `defval` value will be used if all previous are null. The default is
everything after the first `:`, so it may contain colons (`${&my.url:http://host:8080/}`) and may be empty
(`${&my.setting:}`).

A reference that starts with none of `$`, `@` and `&` is resolved as a setting of `zorka.properties`, the same as
with `&` (e.g. `${zorka.log.dir}/trace.trc`), or replaced by its default. A reference stays in the text as it is only
when nothing it names is set and it has no default.


### Online reconfiguration

Administrator can force agent to reload without restarting whole application. It will:

* stop all Modules, in reverse order of their creation, and shut down trappers and agent interfaces;

* reload `zorka.properties` file;

* re-read `extensions` (newly listed Extensions are loaded, Extensions no longer listed stay inert with their Modules
not created, error counters of all Extensions are reset and tripped Extensions are loaded again), build a new Module
registry and create the Modules listed in `modules` (the Zabbix Module starts the Zabbix agent interfaces again with
the new settings, so e.g. the Zabbix port can be changed on the fly);

* probe all already loaded classes against Module Triggers (if `modules.auto` is enabled), so Modules of running
applications are created again;

* reload tracer configuration and reinstrument all classes that have been included or excluded from tracing
(relative to previous configuration);

Agent reconfiguration can be triggered by calling `reload()` method of `zorka:type=ZorkaControl,name=ZorkaControl`
mbean (eg. using jconsole) or by calling `zorka.reload[]` via zabbix interface.

Extension jars are loaded once per JVM: a jar that has changed on disk is not noticed by reload, application needs to
be restarted.

Note that reinstrumenting classes drains permgen on Sun JVM. Agent 'calculates deltas' between reloads in order to
minimize number of reinstrumented classes but administrator still needs to ensure that changes don't exceed safe
threshold (1000 classes consuming around 50MB of permgen is a good rule of thumb).


