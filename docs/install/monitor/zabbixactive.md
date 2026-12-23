---
layout: docs
title: "Zabbix Active & Discovery"
short: "Active"
comment: "zabbix active agent protocol"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 50
doc-idx-3: 30
---

This example assumes that the `Zorka jvm active` template is present. If not, import `templates/zabbix7/zorka_jvm.yaml`
(see [Zabbix templates](zabbix.md#templates)).

### Agent side

The following things must be set in `zorka.properties`:

* `zabbix.active = yes` - to enable active agent;

* `zabbix.server.addr` - address of zabbix server (use `zabbix.active.server.addr` if address differs from standard
zabbix protocol communication);

* `zorka.hostname` - host used to register agent (must be unique);

* `zabbix.active.host.metadata` - set some secure key and `ZORKA_JVM` keyword, for example:

```
zabbix.active.host.metadata = 1qaz2wsx3edc4rfv5tgb ZORKA_JVM
```

### Zabbix side

* go to `Configuration->Actions` screen and select `Auto registration` as event source;

* click `Create action` to open new rule;

* add new condition of type `Host metadata` containing key entered to `zabbix.active.host.metadata` of agent configuration;

* add new condition of type `Host metadata` containing `ZORKA_JVM` word;

* change `Type of calculation` value to `Add`;

* switch to `Operations` tab;

* add new `Add host` operation;

* add new `Link to template` operation, select the `Zorka jvm active` template;



### Active checks related options

Item update intervals are plain seconds or a number with `s`, `m`, `h`, `d` or `w`; items with flexible or scheduling
intervals are skipped with a warning.

* `zabbix.active = no` - enables zabbix active agent;

* `zabbix.active.batch.size = 512` - maximum number of metrics sent every sender cycle;

* `zabbix.active.cache.size = 1024` - maximum number of collected metrics awaiting to be sent to zabbix server; 

* `zabbix.active.check.interval = 120` - defines how often agent will query zabbix server for metrics to check;

* `zabbix.active.message.size = 262144` - maximum size (in bytes) of a reply received from zabbix server; a longer reply
is not read;

* `zabbix.active.sender.interval = 60` - defines how often collected metrics will be sent to zabbix server;

* `zabbix.active.server.addr = ${zabbix.server.addr}` - zabbix server address for handling active requests;
typically this is the same as `zabbix.server.addr`, so no need for changing this setting in most cases;


