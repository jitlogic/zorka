---
layout: docs
title: "EJB monitoring"
short: "EJB"
comment: "monitoring J2EE components"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 60
---

Configuration options for both tracing and monitoring EJB calls are convention used by all EJB-related
Modules (eg. `servers/jbossejb` for JBoss and Wildfly). Common parts of EJB configuration are implemented in Module `ejb`.
Module `ejb` has no Module Trigger; it is created by the Modules of EJB containers (`servers/glassfish`, `servers/wls`,
`servers/jbossejb`) or can be listed in `modules`. Module `servers/jbossejb` also has no Module Trigger and has to be
listed in `modules`, for example `modules = init, ejb, servers/jbossejb`.

EJB monitoring can provide the following information:

* performance statistics for EJB calls;

* contention statistics for EJB calls;

* trace EJB calls;


### Configuration properties for EJB monitoring

Settings for EJB statistics:

* `ejb.stats = yes` - monitor EJB statistics;

* `ejb.stats.mbean` - obsolete and ignored (logs a warning when set): EJB statistics are the metric
`rpc.server.duration`, labelled by `rpc.system` (`ejb`), `rpc.service` (the bean class) and `rpc.method`. Its Zabbix
keys are `rpc.server.calls|errors|time|max|avg1|avg5|avg15|threads[ejb,<class>,<method>]` and `rpc.server.discovery`;
with `ejb.tags` calls are also counted by tag in `zorka.tag.calls|errors|time|max|avg1|avg5|avg15|threads[ejb,<tag>]`;


EJB tracing:

* `ejb.trace = ${tracer}` - enable or disable tracing of EJB requests;

* `ejb.trace.time = ${tracer.min.trace.time}` - minimum EJB invocation time to be submitted;

* `ejb.trace.exclude = **` - comma-separated list of classes and methods that will be excluded (the same rules as for
 general tracer exclusions);

* `ejb.trace.include = **` - comma-separated list of classes and methods that will be included (the same rules as for
 general tracer inclusions);


Settings for EJB parameter processing:

* `ejb.params` - enable EJB parameters processing;

* `ejb.params.include = ` - argument types to be serialized (only basic types and strings are serialized by default);

* `ejb.params.exclude = ` - argument types to be excluded from serialization (takes precedence over includes);

* `ejb.params.prefix = zorka.call.arg.` - prefix for EJB arguments collected by tracer (valid only if both `ejb.trace` and `ejb.params`
are enabled which is the case if `tracer` option is enabled);


### Zabbix keys

EJB statistics are served by the Zabbix key families `rpc.server` and, with `ejb.tags`, `zorka.tag` (see above). Spans of
EJB calls have Trace Type `rpc`, `rpc.system=ejb`, `rpc.service`, `rpc.method`; with `ejb.params` also
`zorka.call.arg.<position>` and `zorka.call.result`.


