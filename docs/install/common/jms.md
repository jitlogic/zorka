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

* `jms.stats.mbean` - obsolete and ignored (logs a warning when set): JMS statistics are the metrics
`messaging.process.duration` (listeners) and `messaging.client.operation.duration` (sends and receives), labelled by
`messaging.system` and `messaging.operation.name` (the destination and consumer group labels are absent). Their Zabbix keys are `messaging.process.calls|errors|time|max|avg1|avg5|avg15|threads[jms,<operation>,,]`
and `messaging.client.*[jms,<operation>,,]` (operation: `process`, `send` or `receive`), with discovery keys
`messaging.process.discovery` and `messaging.client.discovery`;

* `jms.fetch.map.prefix = messaging.jms.message.map.` - prefix of the attributes that hold entries of map messages
(`jms.fetch.map`);

* `jms.fetch.props.prefix = messaging.jms.message.property.` - prefix of the attributes that hold message properties
(`jms.fetch.props`);


JMS listeners tracing:

* `jms.trace = ${tracer}` - enable or disable tracing of JMS requests;

* `jms.trace.time = ${tracer.min.trace.time}` - minimum query execution time to be submitted;


### Zabbix keys

JMS statistics are served by the Zabbix key families `messaging.process` and `messaging.client` (see above). Spans of
JMS messages have Trace Type `messaging` and `messaging.system=jms`.


