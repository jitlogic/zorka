---
layout: docs
title: "Probe Group ejb"
short: "ejb"
comment: "JBoss, WebLogic and GlassFish EJB containers"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 20
---

The Probe Group `ejb` traces and counts calls of Enterprise JavaBeans in the EJB containers of JBoss and WildFly,
WebLogic and GlassFish. Its settings are read by Module `ejb`, which has no Module Trigger: the Modules of the
containers (`servers/glassfish`, `servers/wls`) create it, and `servers/jbossejb`, which has no Module Trigger either,
is listed in `modules`, for example `modules = init, ejb, servers/jbossejb`.

## Key and default

- Key `ejb.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `ejb.instrument = no` no EJB Probe is registered and the metrics of the group are not exported.
- Data options: `ejb.stats` (keep statistics, default yes), `ejb.trace` (trace EJB calls, default `tracer`), `ejb.trace.time` (minimum call time of a trace, default `tracer.min.trace.time`), `ejb.params` (format call arguments and result, default `ejb.trace`), `ejb.params.prefix` (prefix of argument attributes, default `zorka.call.arg.`), `ejb.params.include` and `ejb.params.exclude` (argument classes whose `toString()` is called), `ejb.params.include.beans` and `ejb.params.exclude.beans` (beans whose calls are formatted), `ejb.tags` (count calls by tag, default no) with the classifiers `ejb.tags.0`, `ejb.tags.N`, `ejb.tags.N.class` and `ejb.tags.N.method`.
- Replaces the obsolete key `ejb`: the agent logs one warning and ignores it; use `ejb.instrument`. WebLogic ignored that key before and follows `ejb.instrument` now. The key `ejb.stats.mbean` is obsolete and ignored too: statistics are the metric `rpc.server.duration`.

## Libraries and Boot lines

- Library JBoss 4 and 5 (Probe `JBOSS_EJB`), JBoss AS 6 and 7 and WildFly (Probe `JBOSS_EJB3`), Oracle WebLogic and Oracle GlassFish. The Probes hook the vendor classes of the containers, which have the same names under `javax` and under `jakarta`, so one Probe serves both namespaces; no version range is tested.
- Not managed by any Boot line; no e2e stack.

## Probes

- Probe `JBOSS_EJB` (Module `servers/jbossejb`): hooks `org.jboss.ejb.Container#invoke`; records the call of the invocation, its class, method, arguments and result.
- Probe `JBOSS_EJB3` (Module `servers/jbossejb`): hooks `org.jboss.ejb3.proxy.impl.handler.session.SessionProxyInvocationHandlerBase#invoke`; records the call of the bean method. It reads no trace context from the call; with `tracer.distributed = yes` its Span stays in the Trace of the Span around it, with `span.kind` `COMPONENT`.
- Probe `WLS_EJB` (Module `servers/wls`): hooks `weblogic.ejb.container.internal.SessionLocalMethodInvoker#invoke` and `weblogic.ejb.container.internal.SessionRemoteMethodInvoker#invoke`; records the call of the session bean method.
- Probe `GLASSFISH_EJB` (Module `servers/glassfish`): hooks `com.sun.ejb.containers.EJBObjectInvocationHandler#invoke` and `com.sun.ejb.containers.EJBHomeInvocationHandler#invoke`; records the call of the bean method.

## Trace Types and attributes

- Trace Type `rpc`; technology attribute `rpc.system` (always `ejb`); attributes `rpc.service` (the bean class), `rpc.method` (the bean method), `zorka.call.arg.N` (the arguments, with `ejb.params`) and `zorka.call.result` (the result, with `ejb.params`). Names are described in `install/common/names.md`.

## Metrics

- Metric `rpc.server.duration` (seconds, per call): Prometheus `rpc_server_duration_seconds` with labels `rpc_system`, `rpc_service`, `rpc_method` (and `error_type` for failed calls); Zabbix keys `rpc.server.calls[{#SYSTEM},{#SERVICE},{#METHOD}]`, `rpc.server.errors`, `rpc.server.time`, `rpc.server.max`, `rpc.server.avg1`, `rpc.server.avg5`, `rpc.server.avg15`, `rpc.server.threads` and `rpc.server.discovery`, LLD macros `{#SYSTEM}`, `{#SERVICE}`, `{#METHOD}`. `rpc.server.threads` is not measured for this group and reads 0.
- Metric `zorka.tag.duration` (seconds, only with `ejb.tags`): Prometheus `zorka_tag_duration_seconds` with labels `zorka_tag_group` and `zorka_tag`; Zabbix keys `zorka.tag.calls[{#GROUP},{#TAG}]` and the other `zorka.tag` keys, LLD macros `{#GROUP}`, `{#TAG}`. The group name `ejb` is the value of `zorka.tag.group`. `zorka.tag.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_ejb.yaml`; templates `Zorka ejb` and `Zorka ejb active`; items and discovery of the calls, errors and times of EJB methods.

## Limits

- Not covered: EJB containers other than the three above, and newer entry points of their servers (for example the EJB interceptors of WildFly); Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
