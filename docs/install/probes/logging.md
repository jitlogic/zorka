---
layout: docs
title: "Probe Group logging"
short: "logging"
comment: "Log events of Logback and Log4j2 counted by level"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 88
---

The Probe Group `logging` (Module `logging`) counts the log events the application dispatches to its appenders, by
level, in Logback and in Log4j2. An event counts once, however many appenders, parent loggers or logger configs it
reaches. The group creates no Span and registers no appender or filter.

The Module is created by its Module Triggers `ch.qos.logback.classic.` and `org.apache.logging.log4j.core.`, or listed
in `modules`, for example `modules = init, logging`.

## Key and default

- Key `logging.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `logging.instrument = no` no Probe of the group is registered and its metric is not exported. No data options and no obsolete keys.
- The metric needs no tracer.

## Libraries and Boot lines

- Library Logback (`logback-classic`) 1.4.11 to 1.6.8, managed by every Boot line from 3.0 to 4.2.
- Library Log4j2 (`log4j-core`) 2.19.0 to 2.26.1, managed by every Boot line from 3.0 to 4.2.

## Probes

- Probe `LOGBACK_EVENTS`: hooks `ch.qos.logback.classic.Logger#callAppenders(ILoggingEvent)`; counts the event under its level. Logback calls it once for an event, also when the event goes on to the appenders of parent loggers.
- Probe `LOG4J2_EVENTS`: hooks `org.apache.logging.log4j.core.config.LoggerConfig#processLogEvent(LogEvent, LoggerConfigPredicate)`; counts the event under its standard level: a custom level counts in the band it falls into, `OFF` as `fatal` and `ALL` as `trace`. The calls of parent configs and the pass of the background thread of an async logger config are not counted again.
- Both Probes read only the level of the event: never the message, arguments, throwable, logger name, markers, MDC or appenders.

## Trace Types and attributes

- No Trace Type and no Span attribute. `logging.level` is a label of the metric only: `fatal`, `error`, `warn`, `info`, `debug` or `trace`. Logback has no `fatal` level.
- Names are described in `install/common/names.md`.

## Metrics

- Metric `logging.events` (a counter of events), label `logging.level`: Prometheus `logging_events_total`; Zabbix keys `logging.events.count[<level>]`, `logging.events.count[]` for all levels, and the statistic `discovery` of the family (macro `{#LEVEL}`), which the template does not use.
- A level has a series from its first event.

## Template

- File `templates/zabbix7/zorka_logging.yaml`; templates `Zorka logging` and `Zorka logging active`; the static items `logging.events.count[]` and `logging.events.count[<level>]` for `fatal`, `error`, `warn`, `info`, `debug` and `trace`. No discovery rule and no triggers.

## Limits

- Not counted: events below the level of the logger, events a Logback TurboFilter or a Log4j2 filter of the context or of a logger config denies, and events that an all-async logger of Log4j2 (context selector `AsyncLoggerContextSelector` or `BasicAsyncLoggerContextSelector`) discards at a full queue, because such a logger dispatches on its background thread.
- Counted although no appender may write them: events that appender filters drop later, and events that an async logger config of Log4j2 (`<AsyncLogger>` or `<AsyncRoot>` in its configuration) discards at a full queue, because they are counted before they are queued.
- While one event is dispatched, no other event of the same thread is counted: what appender code logs, also into the other backend, is left out. So an event bridged from one backend into the other by an appender counts once.
- JUL, the Log4j API and other logging APIs are counted only when they are bridged into Logback or Log4j2 (`jul-to-slf4j`, `log4j-to-slf4j`, `log4j-jul`), at the level the bridge gives them: `log4j-to-slf4j` turns `FATAL` into `error`. Other logging backends are not covered.
- Events that a Logback socket receiver gets from another JVM are dispatched here and counted.
- No counts per logger or appender, no queue length or discard count of asynchronous appenders, no log messages, MDC or logger names, and no trace id in log lines.
