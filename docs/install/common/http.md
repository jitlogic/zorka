---
layout: docs
title: "HTTP Monitoring"
short: "HTTP"
comment: "for all supported web containers"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 40
---


Configuration options for both tracing and monitoring HTTP requests are a convention used by all HTTP related extension
Modules (eg. `apache/catalina` for Tomcat and all its derivatives/wrappers).

HTTP monitoring can provide the following information:

* http performance metrics: number of HTTP requests, average and peak processing time for HTTP requests, in the
metric `http.server.request.duration` (by method and status code);

* http contention metrics: peak number of threads concurrently processing HTTP requests (the `threads` key of the
family `http.server`);

* tracing (profiling) HTTP requests;

HTTP monitoring is implemented in two kinds of Modules: general HTTP monitoring parts (`http`) and application server
specific parts (eg. `apache/catalina`, `servers/jetty`, `servers/undertow`). The server specific Module creates `http`
itself, and is created automatically when classes of the server are loaded (see [Built-in Modules](modules.md)).

With Zabbix, the metric is served by the keys of the family `http.server`: `http.server.calls`, `errors`, `time`,
`max`, `avg1`, `avg5`, `avg15` and `threads` take the method and the status code as arguments
(`http.server.calls[GET,404]`; missing arguments sum all series), and `http.server.discovery` lists the series.
Also, there is a bunch of configuration options that can be used to fine-tune HTTP monitoring. See next section for
more details.

Spans of HTTP requests have Trace Type `http` and `span.kind=SERVER`. They carry `url.path`, `http.request.method`,
`http.response.status_code`, `enduser.id` and, when the request ends with an exception, `error.type` and
`exception.message`. Request and response headers are `http.request.header.<name>` and
`http.response.header.<name>` (lower-case names, the first value), cookies are `http.request.cookie.<name>` and
`http.response.cookie.<name>`, and parameters are `http.request.param.<name>`. The `Location` header of a redirect is
`http.response.header.location` (a response header like the others, so it follows `http.headers.*`). For the names of zorka's own, see [Names](names.md).

### Configuration properties for HTTP monitoring

This section describes options for standard HTTP monitoring elements.


Settings for HTTP statistics:

* `http.stats = yes` - monitor HTTP statistis;

* `http.stats.congestion = yes` - monitor congestion on HTTP processing (must have `http.stats = yes` in order to work correctly);

* `http.stats.mbean` - obsolete: the statistics are the metric `http.server.request.duration`, not an MBean; the agent
logs a warning when the key is set;

* `http.error.codes` - error status codes; note that there is a default list of HTTP status codes considered as errors,
so this property does not need to be set in most cases;


Settings for HTTP tracing:

* `http.trace = ${tracer}` - enable or disable tracing of HTTP requests;

* `http.trace.time = ${tracer.min.trace.time}` - minimum execution time of collected http trace (traces that execute faster will be dropped);

* `http.trace.exclude` - contains comma-separated list of URIs (strings or regular expressions when starting with `~`
character) that will be excluded from tracing; if this option is used, all URIs will traced with exception of those on list;

* `http.trace.include` - contains comma-separated list of URIs (strings or regular expressions when starting with `~`
character)


Settings for processing of HTTP parameters:

* `http.params` - whenever HTTP parameters should be processed (and used by tracer); defaults to the value of `http.trace`;

* `http.params.exclude = <none>` - comma-separated list of omitted HTTP parameter names (exact names only);

* `http.params.prefix = http.request.param.` - prefix of parameter attributes in tracer data;

* `http.param.maxlen = 256` - maximum length of single HTTP parameter - parameter will be truncated if longer;


Settings for processing of HTTP cookies:

* `http.cookies` - whenever HTTP cookies should be processed; defaults to the value of `http.trace`;

* `http.cookies.exclude` - comma-separated list of omitted HTTP cookie names (exact names or regular
expressions when starting with `~`);

* `http.cookies.include` - comma-separated list of HTTP cookies to be collected by tracer (exact names or regular
expressions starting with `~`); if this option is used, only cookies from this list will be collected and remaining
ones will be dropped;

* `http.cookies.iprefix = http.request.cookie.`, `http.cookies.oprefix = http.response.cookie.` - request and
response cookies prefixes in tracer data;

* `http.cookie.maxlen = 128` - maximum length of a single HTTP cookie - cookie will be truncated if longer;


Settings for HTTP headers processing:

* `http.headers` - whenever HTTP headers should be processed; defaults to the value of `http.trace`;

* `http.headers.exclude` - comma-separated list of omitted HTTP headers names (exact names or regular
expressions when starting with `~`; names match case-insensitively);

* `http.headers.include` - comma-separated list of HTTP headers to be collected by tracer (exact names or regular
expressions starting with `~`; names match case-insensitively); if this option is used, only headers from this
list will be collected and remaining ones will be dropped;

* `http.headers.iprefix = http.request.header.`, `http.headers.oprefix = http.response.header.` - request and
response headers prefixes in tracer data; header names are lower-cased;

* `http.headers.maxlen = 256` - maximum length of a single HTTP header - header will be truncated if longer;


### Tagging and classifying HTTP requests

Zorka agent can separate incoming HTTP requests and keep separate statistics for various parts of web application.
Administrator can add arbitrary number of rules assigning URIs to tags, option enabling tagging and default tag for
requests that do not match any rule. The following options are used to enable filtering:

* `http.tags = yes` - enables tagging;

* `http.tags.0 = MY_DEFAULT_TAG` - default tag (for all requests that don't match any of defined rules);

* `http.tags.<n> = MY_TAG` - where `<n>` is rule number - tag name used to statistics collection;

* `http.tags.<n>.uri = uri-regex` - regular expression that will be used to match HTTP requests;

Numbers should be consecutive and start with 1. The calls are counted in the metric `zorka.tag.duration`, with labels
`zorka.tag.group` (always `http` here) and `zorka.tag`. Collected statistics will be available using the following
queries:

* `zorka.tag.discovery` - zabbix discovery of all tags; the tag name will be stored as variable `{#TAG}`;

* `zorka.tag.calls[http,"MY_TAG"]`, `zorka.tag.errors[http,"MY_TAG"]`, `zorka.tag.max[http,"MY_TAG"]`,
`zorka.tag.avg1[http,"MY_TAG"]`, `zorka.tag.avg5[http,"MY_TAG"]`, `zorka.tag.avg15[http,"MY_TAG"]` - all usual
counters; substitute `"MY_TAG"` with appropriate tag name;

The keys `http.tags.<n>.desc` are obsolete (the discovery lists tag names only); the agent logs a warning when one is set.
