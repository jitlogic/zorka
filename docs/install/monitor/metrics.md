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

* legacy scanner samples: JMX scans (`zorka_stats` and the JVM statistics) keep their names.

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


### Filtering metrics

There are two settings that can be used for filtering metrics: `metrics.filter.include.<name>` and
`metrics.filter.exclude.<name>`. If there are no included metrics defined, agent will send all metrics that do not
match any exclusion filter. Inclusions/exclusions are defined as named value maps, for example:

```
metrics.filter.include.zorka = zorka:type=ZorkaStats,*
metrics.filter.include.java = java.lang:*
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


### Prometheus Push Gateway

Prometheus is now supported only in push mode. Note that this is generally not recommended, 
yet this is sometimes useful and for now Zorka lacks support for standard scrapping mode. Data 
is sent via HTTP using prometheus text format. Available options:

* `prometheus.push = no` - enables Prometheus Push Gateway output;

* `prometheus.push.url = http://localhost:9191` - URL to Push Gateway;

* `prometheus.push.prefix = zorka` - prefix added to all metric names;

* `prometheus.push.chunk.size = 4096` - limits amount of data sent by individual requests; 


### Prometheus Scrapping Mode

Prometheus metrics are exposed via HTTP server built into agent. In order to enable metrics endpoint, internal
HTTP server and prometheus have to be enabled:

```
zorka.http = yes
prometheus = no
```

Metrics will be available at port 8641 of application server: `http://appsrv1.myapp.comm:8641/metrics`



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


