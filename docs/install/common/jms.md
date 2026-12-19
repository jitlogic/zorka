---
layout: docs
title: "JMS monitoring"
short: "JMS"
comment: "message queues and listeners"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 70
---


JMS monitoring is implemented in Module `jms`. Agent instruments all classes implementing `MessageListener`,
`MessageProducer` or `MessageConsumer` interface. For message listeners full traces (`JMS` type) of message handling can be
implemented. For message producers and consumers message attributes are collected that can be submitted to collector if
instrumented methods are called inside an existing trace.


### Enabling JMS instrumentation

Module `jms` is created automatically by its Module Trigger (`javax.jms`) when JMS classes are loaded. To create it
explicitly, add it to `modules` property in `zorka.properties`. Note that it is also created by Modules for application
servers that support JMS (eg. Glassfish, WebLogic).


### Configuration options reference


Settings for JMS statistics:

* `jms.stats = yes` - monitor JMS statistics;

* `jms.generic = yes` - instrument generic JMS interfaces (this can be disabled if Modules for specific application
servers provide their own implementations);

* `jms.stats.mbean = zorka:type=ZorkaStats,name=JMS` - mbean name for JMS statistics;


JMS listeners tracing:

* `jms.trace = ${tracer}` - enable or disable tracing of JMS requests;

* `jms.trace.time = ${tracer.min.trace.time}` - minimum query execution time to be submitted;


### Zabbix templates

Templates described below have been created for generic JMS monitoring and should work with all JMS-aware application
servers and JMS client libraries:

* `Template_Zorka_JMS.xml` - general JMS statistics;


