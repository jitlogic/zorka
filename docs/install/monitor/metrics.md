---
layout: docs
title: "Metrics Push"
short: "Metrics"
comment: "InfluxDB, Graphite, OpenTSDB, Prometheus etc."
doc-level: 3
doc-idx-1: 10
doc-idx-2: 50
doc-idx-3: 10
---

Metrics push subsystem actively sends performance metrics to time series storage servers: 
InfluxDB, Prometheus (via Push Gateway), Graphite and OpenTSDB, and publishes them for Prometheus at `/metrics`.
Push outputs are configured by Module `metrics`. Two kinds of metrics reach the outputs:

* declared metrics: Modules declare them with OpenTelemetry names (see the extension guide, section Metrics);
the agent's metric collector exports them under the names described in "Metric names" below;

* legacy scanner samples: the JMX scan `zorka_stats` keeps its name.

Metrics are represented by name, value, timestamp and a set of named attributes. 
Administrator can filter which metrics are to be sent and which attributes will be sent. Also 
it is possible to add extra attributes (constant), for example for identifying agent, 
application or environment/location. 


### Metric collector

One collector per agent collects the declared metrics. It starts when the first metric is declared and runs every
`metrics.interval` milliseconds after `metrics.delay` milliseconds (both default to `10000`), also when Module
`metrics` is off. Each cycle runs the Modules' collection callbacks and closes the interval of the per-interval
values (longest call, peak of calls in flight); only when Module `metrics` is on it sends the samples (record
`OTEL_METRICS`) to the configured outputs.


### Metric names

Declared metrics are exported under names made from their OpenTelemetry name, unit and kind, after the
OpenTelemetry rules for Prometheus compatibility. Prometheus (`/metrics` and Push Gateway) uses `_` as separator;
InfluxDB, OpenTSDB and Graphite use `.`:

* the OpenTelemetry name, with `.` turned into the separator (in Prometheus, every other character outside
`[A-Za-z0-9_]` becomes `_` as well);

* then the unit word: `s` gives `seconds`, `ms` `milliseconds`, `us` `microseconds`, `ns` `nanoseconds`, `min`
`minutes`, `h` `hours`, `d` `days`, `By` `bytes`, `KiBy` `kibibytes` (and the other byte multiples), `%` `percent`;
unit `1` gives `ratio` for gauges and nothing for counters; annotations in braces (`{request}`) are dropped; a unit
`X/Y` gives `X_per_<Y in singular>` (`By/s` gives `bytes_per_second`, `{packet}/s` gives `per_second`); an unknown
unit is used as it is, with characters outside `[A-Za-z0-9_]` turned into `_`;

* counters end with `total`;

* the unit word and `total` are not added again when the name already ends with them (`x.seconds` in `s` stays
`x_seconds`);

* call metrics (OpenTelemetry histograms) have three kinds of samples: `_bucket` (one per bucket bound with label
`le`, today only `le="+Inf"`, equal to the count), `_count` and `_sum` (in seconds for unit `s`, in milliseconds
for unit `ms`); InfluxDB, OpenTSDB and Graphite get only count and sum;

* labels are the OpenTelemetry attribute names, with `.` turned into `_` in Prometheus; a series of a call metric
that ended in an error has label `error.type` (`error_type`) last; a label whose value is absent is left out.

Prometheus gets one `# TYPE` line per metric (`histogram`, `counter` or `gauge`; no `# HELP`), with all its
samples below it. Label values are escaped as the Prometheus text format requires (`\` as `\\`, `"` as `\"`, a
new line as `\n`); this applies to legacy samples too. Examples:

```
# TYPE http_server_request_duration_seconds histogram
http_server_request_duration_seconds_bucket{http_route="/a",http_request_method="GET",le="+Inf"} 2
http_server_request_duration_seconds_count{http_route="/a",http_request_method="GET"} 2
http_server_request_duration_seconds_sum{http_route="/a",http_request_method="GET"} 0.0035
http_server_request_duration_seconds_count{http_route="/a",http_request_method="GET",error_type="500"} 1
# TYPE jvm_class_loaded_total counter
jvm_class_loaded_total 10234
# TYPE jvm_memory_used_bytes gauge
jvm_memory_used_bytes{jvm_memory_pool_name="G1 Eden Space",jvm_memory_type="heap"} 1.2582912E7
```

The same call metric in InfluxDB, OpenTSDB and Graphite: `http.server.request.duration.seconds.count` and
`http.server.request.duration.seconds.sum`, labels `http.route`, `http.request.method`.


### JVM metrics

Module `metrics` declares the JVM's own metrics when it is on, under OpenTelemetry names (the JVM semantic
conventions), and refreshes them once per collector cycle from the `java.lang.management` MXBeans. They have no
Zabbix family: the `jvm.*` Zabbix keys of Module `jvm` (`jvm.memutil`, `jvm.heaputil`, `jvm.fdutil`, ...) are
unchanged. Name, unit, labels, Prometheus name:

* `jvm.memory.used` (`By`, gauge; labels `jvm.memory.pool.name`, `jvm.memory.type` = `heap` or `non_heap`): used
memory of each memory pool; Prometheus `jvm_memory_used_bytes`;

* `jvm.memory.limit` (`By`, gauge; same labels): maximum size of each pool that has one; `jvm_memory_limit_bytes`;

* `jvm.gc.duration` (`s`, call metric; label `jvm.gc.name`): number and total time of the collections of each
collector, as the JVM reports them (time in milliseconds);
`jvm_gc_duration_seconds_count`, `_sum`, `_bucket`;

* `jvm.thread.count` (`{thread}`, gauge; label `jvm.thread.daemon` = `true` or `false`): live threads;
`jvm_thread_count`;

* `jvm.thread.started` (`{thread}`, counter): threads started since the JVM began (zorka's own name, OpenTelemetry
has none); `jvm_thread_started_total`;

* `jvm.class.count` (`{class}`, gauge): loaded classes; `jvm_class_count`;

* `jvm.class.loaded` and `jvm.class.unloaded` (`{class}`, counters): classes loaded and unloaded since the JVM
began; `jvm_class_loaded_total`, `jvm_class_unloaded_total`;

* `jvm.file_descriptor.count` and `jvm.file_descriptor.limit` (`{file_descriptor}`, gauges): open and maximum file
descriptors, on Unix only; `jvm_file_descriptor_count`, `jvm_file_descriptor_limit`;

* `jvm.cpu.time` (`s`, counter): CPU time of the process; counted in whole seconds; `jvm_cpu_time_seconds_total`;

* `jvm.cpu.recent_utilization` (`1`, gauge): recent CPU load of the process, 0 to 1, absent while the JVM cannot
tell; `jvm_cpu_recent_utilization_ratio`;

* `process.uptime` (`s`, gauge): how long the JVM runs; `process_uptime_seconds`.

A metric whose source the JVM does not provide (the file descriptors and process CPU come from the
`java.lang:type=OperatingSystem` MBean of MBean server `java`) has no series. A memory pool the JVM removes loses
its series. These metrics replace the JVM scan of earlier versions (`jvm.memory.max`, `jvm.threads.all`,
`process.files.open`, ..., with `type` and `name` labels).


### Series limit

* `metrics.series.max = 1000` - maximum number of series (distinct label value combinations) of one declared
metric, read when the metric is created.

Label combinations beyond the limit are counted together in one overflow series whose only label is
`otel.metric.overflow="true"` (Prometheus: `otel_metric_overflow="true"`), so the totals stay right. The first
overflow of a metric logs one warning; every overflowed update increments the agent diagnostic counter
`MetricOverflows`.


### `zorka_stats`

`zorka_stats` (`zorka_stats_calls_count`, `zorka_stats_calls_sum`, `zorka_stats_errors`) is the legacy scan of
the `zorka:type=ZorkaStats,*` MBeans, that is of the statistics Modules collect with `zorkaStats`. Declared metrics
are never registered as MBeans and never appear in `zorka_stats`.


### Zabbix family keys

A declared metric with a Zabbix family (for example `http.server` for `http.server.request.duration`) is also
answered by the Zabbix agent as keys `<family>.<stat>[<label values>]`. The keys exist while the metric is
declared: they appear when a Module declares it (in an enabled Probe Group) and go when the last Module declaring
it stops. A Zabbix family is not the same thing as the metric's exported name.

* Arguments are label values in the order of the metric's labels (for example route, then method). A missing
or empty argument matches any value: `http.server.calls[]` counts all calls, `http.server.calls[/a]` the calls on
`/a` with any method, `http.server.calls[,GET]` the `GET` calls on any route.

* The values of all matching series are summed (`max` takes the maximum). Series of failed calls (error types)
count with the others. Series past `metrics.series.max` count only for a key without arguments, or with all of them
empty.

* No matching series: `0`; averages and gauge values are not available (no value) instead.

* More arguments than the metric has labels: the request fails with `wrong number of arguments`.

Statistics of a call metric (times in milliseconds whatever the metric's unit):

* `<family>.calls` - number of calls;

* `<family>.errors` - number of calls that ended in an error (with an `error.type`);

* `<family>.time` - total time of the calls (ms, an integer);

* `<family>.max` - longest call of the last collection interval (ms, decimal), as of the last collector cycle
(`metrics.interval`);

* `<family>.avg1`, `<family>.avg5`, `<family>.avg15` - average call time (ms per call) over the last 1, 5 or 15
minutes, measured between the reads of the key: the first read of a key with given arguments has no value, a later
read gives (time - time then) / (calls - calls then), measured from the oldest read within the window, or from the
previous read when that one is older than the window; `0` when the matching series had no calls in between; no value
on any read when no series matches;

* `<family>.threads` - peak number of calls in flight in the last collection interval, for the Probes that count
calls when they begin; `0` otherwise; arguments are ignored.

Counter: `<family>.count` (sum of the counted values). Gauge: `<family>.value` (sum of the current values).

Keys of a metric declared by an Extension Module must start with `<extension id>.`, as every key of an Extension:
a family without that prefix gives no keys and one configuration error, and the metric is still exported. A key a
built-in Module already has is kept; the Extension's key is refused (a configuration error), and a built-in key
replaces an Extension's key of the same name. Two metrics with the same family: the second one gets no keys (a
configuration error).

Examples:

```
http.server.calls[/a,GET]
http.server.errors[]
http.server.avg5[/a]
```


### Low-level discovery

`<family>.discovery` returns the label value sets of the metric for Zabbix low-level discovery, one row per
distinct set (error types folded into it, the overflow series left out); arguments are ignored:

```
{"data":[{"{#ROUTE}":"\/a","{#METHOD}":"GET"},{"{#ROUTE}":"\/b","{#METHOD}":"POST"}]}
```

* A macro is `{#X}`, X being the last `.`-separated part of the label's attribute name in upper case, with every
character other than `A-Z` and `0-9` turned into `_`: `http.route` gives `{#ROUTE}`, `http.request.method`
`{#METHOD}`.

* When two labels of a metric would get the same macro, every label of that metric uses its whole attribute name
instead: `server.address` and `client.address` give `{#SERVER_ADDRESS}` and `{#CLIENT_ADDRESS}`.

* An absent label value is an empty string in a row, matched by an empty argument.

* `/` is written as `\/` (valid JSON, which Zabbix reads as `/`).

* State gauges (pools, executors, servers, caches read from live objects) have keys
`<family>.<stat>[<instance>,<const label values…>]` and a `<family>.discovery` with one row per live instance, the
macro made from the instance label (`{"data":[{"{#NAME}":"pool-1"}]}`). A set tracks at most `metrics.series.max`
objects; further ones are counted in the agent diagnostics counter `StateDropped`. Gauge sets of one family and
instance label declared by several Modules or pool libraries share the family's keys and its discovery, and an object
tracked in sets of several families of one instance label keeps one instance name (within one family, names stay
unique).

* Database metrics are shared by every store (SQL, LDAP and the data stores): `db.client.operation.duration`
(family `db.client`, labels `db.system.name`, `db.namespace`, `db.operation.name`, `db.collection.name`,
`server.address`, a missing one is absent), `db.client.response.returned_rows` (a counter of rows, family
`db.client.returned_rows`), the pool gauges `db.client.connection.count|max|pending_requests` (family
`db.client.connection`) and `db.client.connection.idle.max|idle.min` (family `db.client.connection.idle`), labelled
`db.client.connection.pool.name`, `db.client.connection.timeouts` and `db.client.connection.wait_time` (families
`db.client.connection.timeouts`, `db.client.connection.wait`); their Zabbix 7.0 templates are in `zorka_db.yaml`.

* Messaging metrics are shared by every messaging client (JMS, Kafka, RabbitMQ, ...): `messaging.client.operation.duration`
(family `messaging.client`), `messaging.process.duration` (family `messaging.process`), and the counters
`messaging.client.sent.messages` (family `messaging.sent`) and `messaging.client.consumed.messages` (family
`messaging.consumed`), labelled `messaging.system`, `messaging.operation.name`, `messaging.destination.name` and
`messaging.consumer.group.name`; a label a client does not know is absent (an empty Zabbix argument), and a temporary or
anonymous destination is labelled `(temporary)`. `messaging.client.sent.messages` also carries `error.type` for a
failed send; the Zabbix `messaging.sent` keys take the four other labels and sum over it. Their Zabbix 7.0 templates
are in `zorka_messaging.yaml`.


### Filtering metrics

There are two settings that can be used for filtering metrics: `metrics.filter.include.<name>` and
`metrics.filter.exclude.<name>`. If there are no included metrics defined, agent will send all metrics that do not
match any exclusion filter. Inclusions/exclusions are defined as named value maps, for example:

```
metrics.filter.include.zorka = zorka:type=ZorkaStats,*
metrics.filter.include.jvm = otel:jvm.*,*
metrics.filter.exclude.diag = zorka:type=ZorkaStats,name=Diagnostic,*
metrics.filter.exclude.tomcat = Catalina:*
metrics.filter.exclude.calls = otel:http.server.request.duration,*
``` 

Basic filtering form is similar to JMX object name masks with attribute name extension and regular expressions
 if prefixed with `~` character:

```
domain.name:attr1=val1,attr2=mask2*,attr3=*,attr4=~[a-z].*,metric,*
``` 

There is special attribute without value that represents metric name. Only one such attribute can be defined. 
For example:

```
zorka:name=HttpStats,type=ZorkaStats,attr=stats,tag=ALL,calls
```

Example above is closed filter. It means that any sample having more attributes than stated in filter expression
will not match. Previous example represents open filter that accepts additional attributes. As metric name can be
either mask or regular expression, there is one ambivalence that is `*` symbol. It cannot be used as metric mask,
omitting metric name in filter expressions means metric with any name. 

Declared metrics have domain `otel`, their OpenTelemetry name as metric name (`http.server.request.duration`, not
the exported name) and their OpenTelemetry attributes as attributes. As their series have labels, a filter for them
needs the open form (`otel:<name>,*`). Attribute conditions work only for attribute names without dots (the filter
syntax accepts letters and digits only), so they cannot select by `http.route`.


### Constant attributes

Additional attributes can be defined using `agent.attrs` settings - the same as for tracers. This is attribute map, 
for example:

```
agent.attrs.host = ${&zorka.hostname}
agent.attrs.app = MYAPP
agent.attrs.env = PROD
agent.attrs.location = DC1
```

### Attribute filtering

Attribute filters can be used to limit amount of attributes sent to external systems.  
Filters are configured in similar way to metric filters.

* `metrics.attr.exclude = ...` - comma-separated list of attributes to be excluded from 
submitted metrics; due to performance considerations these must be exact names, not masks;

* `metrics.attr.include = ...` - comma-separated list of attributes to be included in 
submitted metrics; if present all other attributes will be excluded;

For declared metrics both lists name OpenTelemetry attributes (`http.request.method`, not `http_request_method`).


### Configuring outputs

There are several integration modules for several time series storage systems. Agent can 
work with several systems at once. By default there in one configuration for each supported 
system type but it is possible to define additional outputs for the same system type 
(eg. InfluxDB), see Module `metrics` for more details. 


### InfluxDB

InfluxDB metrics are sent via HTTP using InfluxDB text format. Available options:   

* `influxdb = no` - enables InfluxDB output; 

* `influxdb.url = http://localhost:8086` - URL to data server;

* `influxdb.db = zorka` - database name; 

* `influxdb.user = <username>` - user name when authentication enabled;

* `influxdb.pass = <password>` - password when authentication enabled;

* `influxdb.prefix = zorka` - prefix added to all metric names;

* `influxdb.chunk.size = 4096` - limits amount of data sent by individual HTTP requests;


### OpenTSDB

OpenTSDB metrics are sent via HTTP using JSON API. Available options: 

* `opentsdb = no` - enables OpenTSDB output;

* `opentsdb.url = http://localhost:4242` - URL to data server;

* `opentsdb.report = none` - error reporting (`none` for no report, `summary` for summary 
report, `detail` for detailed report);

* `opentsdb.prefix = zorka` - prefix added to all metric names;

* `opentsdb.chunk.size = 4096` - limits amount of data sent by individual requests;

Note that OpenTSDB has its own chunk size limit that cannot be exceeded. Limit set in agent 
must be lower. See `tsd.http.request.enable_chunked`, `tsd.http.request.max_chunk` properties 
in [OpenTSDB configuration](http://opentsdb.net/docs/build/html/user_guide/configuration.html). 


### Graphite Integration

Graphite metrics are sent via TCP using graphite text format. Available options:

* `graphite = no` - enables Graphite output;

* `graphite.addr = 127.0.0.1:2003` - address and port on which Graphite is listening;

* `graphite.prefix = zorka` - prefix added to all metric names;

* `graphite.chunk.size = 4096` - limits amount of data sent by individual requests; 

* `graphite.timeout = 30000` - milliseconds sending one chunk may take, when Graphite stops reading; the chunk is then
dropped and the connection closed; 0 = no limit;


### Prometheus Push Gateway

Pushing to Prometheus is generally not recommended, yet it is sometimes useful. Data is sent via HTTP using
prometheus text format. Available options:

* `prometheus.push = no` - enables Prometheus Push Gateway output;

* `prometheus.push.url = http://localhost:9191` - URL to Push Gateway;

* `prometheus.push.prefix = zorka` - prefix added to all metric names;

* `prometheus.push.chunk.size = 4096` - limits amount of data sent by individual requests; 


### Prometheus Scrapping Mode

Prometheus metrics are exposed via HTTP server built into agent. In order to enable metrics endpoint, internal
HTTP server and prometheus have to be enabled:

```
zorka.http = yes
prometheus = yes
```

Metrics will be available at port 8641 of application server: `http://appsrv1.myapp.comm:8641/metrics`

The HTTP server serves 8 connections at once. With more open, it closes those whose client has sent or taken nothing
for a second (the longest first), so an idle connection kept for the next request may go; the other connections wait for
a thread. A connection whose request has arrived is not closed for another while the agent prepares the response; one that
takes a response of several megabytes slowly may be (`/metrics` is far smaller). The server also closes a connection after about 30 seconds without a request, with an unfinished request or with a response the client
has not taken. A Prometheus with a scrape interval over 30 seconds therefore connects anew for each scrape.

To serve them over TLS (the endpoint is then `https://appsrv1.myapp.comm:8641/metrics`), give the same HTTP server a
key store:

```
zorka.http.tls = yes
zorka.http.keystore = /path/to/keystore.jks
zorka.http.keystore.pass = changeit
```

The agent has one built-in HTTP server. The settings `zorka.https` and `zorka.https.*` of a second one are removed (it
never opened a port); a configuration that still has one of them gets one warning at start.



### Appendix A: Setting up InfluxDB

Easiest way to run InfluxDB instance is to start Docker container with it:

```
$ mkdir influxdb ; cd influxdb
$ docker run -p 8086:8086 -v $PWD:/var/lib/influxdb influxdb
```

This will expose InfluxDB on port 8086 of docker host and store datafiles in local working directory.

Now database needs to be created using `CREATE DATABASE` query:

```
$ curl -X POST -G http://localhost:8086/query --data-urlencode "q=CREATE DATABASE zorka"
```

Command should return something like this:

```
{"results":[{"statement_id":0}]}
```

If database was created badly for some reason, it can be removed using `DROP DATABASE` query:

```
curl -X POST -G http://localhost:8086/query --data-urlencode "q=DROP DATABASE zorka"
```

For more information about InfluxDB, installation instructions on Linux distributions see
 [official documentation](https://docs.influxdata.com/influxdb/v1.3/introduction/installation).


