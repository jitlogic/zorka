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

* `zabbix.server.addr` - address of zabbix server; it may be the list that allows passive checks too, see "Which server
gets the active checks" below (use `zabbix.active.server.addr` if the server of active checks is another one);

* `zorka.hostname` - host used to register agent (must be unique);

* `zabbix.active.metadata` - set some secure key and `ZORKA_JVM` keyword, for example:

```
zabbix.active.metadata = 1qaz2wsx3edc4rfv5tgb ZORKA_JVM
```

### Zabbix side

* go to `Configuration->Actions` screen and select `Auto registration` as event source;

* click `Create action` to open new rule;

* add new condition of type `Host metadata` containing key entered to `zabbix.active.metadata` of agent configuration;

* add new condition of type `Host metadata` containing `ZORKA_JVM` word;

* change `Type of calculation` value to `Add`;

* switch to `Operations` tab;

* add new `Add host` operation;

* add new `Link to template` operation, select the `Zorka jvm active` template;



### Which server gets the active checks

With `zabbix.active.server.addr` set, the agent talks to that server.

Otherwise it goes through the addresses of `zabbix.server.addr` in order and talks to the first one that is not the
local machine, that is neither a loopback address nor an address of one of the host's network interfaces (IPv4 or IPv6).
If all of them are local, it takes the first one. So with

    zabbix.server.addr = 127.0.0.1,zabbix.example.com

active checks go to `zabbix.example.com`, and the log says so:

    Active checks go to 'zabbix.example.com', chosen from zabbix.server.addr = '127.0.0.1,zabbix.example.com'

An address given without a port uses `zabbix.server.port`. A port can also be part of the address (`host:port`, and
`[2001:db8::5]:10052` for IPv6), but the passive listener does not accept such an entry, so in a list that serves both
give the port in `zabbix.server.port`.

An address that cannot be used (a name that does not resolve, a port that is not a number from 1 to 65535) is logged
once, with the reason, and passed over. A name that does not resolve is tried again every
`zabbix.active.check.interval` seconds; a wrong port stays wrong until the settings are reloaded. Such a failure does
not move the agent from a remote server to a local address: after a reload it keeps the server it had.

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

* `zabbix.active.server.addr` - zabbix server address for handling active requests, one address; unset by default, when
it is chosen from `zabbix.server.addr`, so no need for setting it in most cases;

* `zabbix.server.port = 10051` - port of the zabbix server for addresses given without one (environment variable
`ZORKA_ZABBIX_SERVER_PORT`);


