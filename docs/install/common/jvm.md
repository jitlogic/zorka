---
layout: docs
title: "JVM Options"
short: "JVM"
comment: "common JVM options"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 30
---


JVM monitoring is done mostly via JMX. Definitions and agent configuration directives for monitoring JVM are implemented
in Module `jvm`. This Module contains definitions that are universal for all three major JVMs (Sun, JRockit and IBM) so
it is always created by the default `init` Module.

There is one configuration property used by Module `jvm` that can be occasionally used:

* `zorka.mbs.autoregister` - if set to `yes`, agent will obtain reference to platform mbean server at boot time;
note that this is disabled by default as Modules supporting specific application servers are mostly responsible for this;


### Memory Pools and GC names in various modes

Depending on vendor and mode, memory pools and garbage collector can have different names.

* Serial collector (` -XX:+UseSerialGC`): has the following memory pools: `Code Cache`, `Eden Space`, `Eden Space`,
`Survivor Space`, `Tenured Gen`, `Perm Gen`; and garbage collectors: `Copy`, `MarkSweepCompact`;

* Parallel Collector (`-XX:+UseParallelGC`, `-XX:+UseParallelOldGC` - with or without serial compaction):
`Code Cache`, `PS Eden Space`, `PS Survivor Space`, `PS Old Gen`, `PS Perm Gen`;
and garbage collectors: `PS Scavenge`, `PS MarkSweep`;

* Concurrent Collector (`-XX:+UseConcMarkSweepGC`): has the following memory pools: `Code Cache`, `Par Eden Space`,
`Par Survivor Space`, `CMS Old Gen`, `CMS Perm Gen`; and garbage collectors: `ParNew`, `ConcurrentMarkSweep`;

* Garbage First Collector (`-XX:+UseG1GC`): has the following memory pools: `Code Cache`, `G1 Eden Space`,
`G1 Survivor Space`, `G1 Old Gen`, `G1 Perm Gen`; and garbage collectors: `G1 Old Generation`, `G1 Young Generation`;



### Zabbix templates for JVM monitoring

`templates/zabbix7/zorka_jvm.yaml` has the Zabbix 7.0 templates `Zorka jvm` (passive checks) and `Zorka jvm active`
(active checks): JVM memory, memory pools and garbage collectors found by low-level discovery (HotSpot and J9), threads,
file descriptors, agent ping and version, with triggers on heap, non-heap and file descriptor use and GC overload
(macros `{$MEM_H}`, `{$MEM_M}`, `{$MEM_L}`, `{$PROD}`). See [Zabbix templates](../monitor/zabbix.md#templates).


