---
layout: docs
title: "Zabbix Integration"
short: "Zabbix"
comment: "with standard zabbix protocol"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 50
doc-idx-3: 20
---
 
Zabbix was the first and remains primary monitoring system Zorka integrates with. Zorka uses native zabbix protocol
and can work in both standard and active mode.

Zabbix can treat it as regular zabbix agent or as zabbix trap generator. Zabbix protocol is enabled by default but
administrator has to set zabbix server IP address and port (if there are more than one monitored java application on
a server):

    zabbix.server.addr = 127.0.0.1,<server-address>
    zabbix.listen.port = 10056


At this point after starting application administrator can use `zabbix_get` command to query zorka agent manually, for
example:

    $ zabbix_get -s 127.0.0.1 -p 10056 -k 'zorka.ls["java", "java.lang:*"]'


### Templates

The agent distribution has Zabbix 7.0 templates in `templates/zabbix7/`, one YAML file per owner of a group of
Zabbix keys (a Probe Group or a Module):

* `zorka_jvm.yaml` - JVM: memory, memory pools and garbage collectors (low-level discovery), threads, file
descriptors, agent ping and version; with triggers;

* `zorka_<owner>.yaml` - the Zabbix families of a Probe Group or Module, for example `zorka_http_server.yaml`
(`http.server`, `http.server.active_requests`), `zorka_http_client.yaml` (`http.client`), `zorka_http_codec.yaml` (`http.server.request.body.codec`, `http.server.response.body.codec`, `http.client.request.body.codec`), `zorka_db.yaml` (`db.client` and the other shared database families), `zorka_messaging.yaml` (`messaging.client`, `messaging.process`, `messaging.sent`, `messaging.consumed`),
`zorka_ejb.yaml`, `zorka_grpc.yaml` (`rpc.client`, and the gRPC series of `rpc.server` under the discovery key
`rpc.server.discovery[grpc]`), `zorka_rsocket.yaml` (the RSocket series of `rpc.client` and `rpc.server`, under
`rpc.client.discovery[rsocket]` and `rpc.server.discovery[rsocket]`), `zorka_soap.yaml`, `zorka_jaxrs.yaml`, `zorka_jobs.yaml` (`job`, `job.last_success.time`),
`zorka_kafka.yaml` (`messaging.kafka.consumer.lag`, `messaging.kafka.consumer.rebalances`, `messaging.kafka.failed_attempts`, `messaging.kafka.dlt`), `zorka_websocket.yaml` (`websocket.sessions`), `zorka_ai.yaml` (`gen_ai.client.operation`, `gen_ai.client.token`); each
family has its totals items (`<family>.calls[]`, ...) and a discovery rule `<family>.discovery[]` with one item
prototype per statistic (see [Metrics](metrics.md));

* `zorka_apache-tomcat.yaml`, `zorka_apache-activemq.yaml` - Tomcat (request processors, thread pools) and ActiveMQ (broker health, queues, topics, broker name in macro `{$AMQ_BROKER}`).

Import a file in Zabbix 7.0 with "Data collection → Templates → Import". Each file holds two templates with the same
items: `Zorka <owner>` (passive checks, Zabbix polls the agent) and `Zorka <owner> active` (active checks, see below).
Link one of the two to a host, never both: they use the same keys. All templates are in template group
`Templates/Applications`.


### Zabbix active agent

Note that this is fresh functionality and it needs to be tested. Zabbix Active Agent protocol allows for tracking 
more data with less overhead. In active mode agent periodically queries zabbix server for item list and sends data 
in batches. As active mode is fairly fresh feature, it is disabled by default. In order to enable active mode, set 
the following properties:

    zabbix.active = yes

Then configuring zabbix active agent, ensure that agent hostname (`zorka.hostname` property) exactly matches host name
configured in zabbix.

[Here is more information about configuring active agent with auto-registration](zabbixactive.md).

### How zabbix queries are processed

Every item key of a zabbix query names a Zabbix Key: a function provided by the agent or by one of its Modules
(or Extensions). Agent calls the function and results are converted to string and returned. Arguments in square
brackets are separated by commas; quoted arguments are passed as strings and unquoted ones as raw tokens, both converted
to the type of the function parameter. There are no expressions and no nested calls. For example:

    zorka.jmx["java","java.lang:type=OperatingSystem","Arch"]

calls Zabbix Key `zorka.jmx` with three string arguments.

If the key is unknown, if the Module providing it was not created (a query never creates a Module), if arguments do not
match the function, if function returns null or error occurs `ZBX_NOTSUPPORTED` is returned and zabbix will mark item
as not supported. Keys provided by Modules are available only while the Module exists.


### Zabbix related config options

* `zabbix = yes` - this setting controls whether Zorka should work as zabbix agent (serving zabbix agent
protocol on some address:port); zabbix protocol is the only one supported at the moment;

* `zabbix.listen.addr = 127.0.0.1` - listen address for zabbix integration;

* `zabbix.listen.port = 10055` - port zabbix agent will listen on;

* `zabbix.server.addr = 127.0.0.1` - zabbix server address; agent will accept connections only from this server; multiple
addresses separated by comma can be added here ([the active agent](zabbixactive.md) talks to one of them); the agent closes
a connection whose request does not arrive whole within 30 seconds, or within 3 seconds when all request threads
(`zorka.req.threads`) are taken and other requests wait. A request that has arrived has `zorka.req.timeout` plus 30 seconds
to wait for a free thread, to be evaluated and to have its answer taken, otherwise its connection is closed too;

* `zabbix.server.port = 10051` - port of the zabbix server, used by the active agent;

