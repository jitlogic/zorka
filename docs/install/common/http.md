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

* http performance statistics: number of HTTP requests, average and peak processing time for HTTP requests;

* http contention statistics: peak number of threads concurrently processing HTTP requests;

* tracing (profiling) HTTP requests;

HTTP monitoring is implemented in two kinds of Modules: general HTTP monitoring parts (`http`) and application server
specific parts (eg. `apache/catalina`, `servers/jetty`, `servers/undertow`). The server specific Module creates `http`
itself, and is created automatically when classes of the server are loaded (see [Built-in Modules](modules.md)).

With Zabbix, use `Template_Zorka_HTTP.xml` template. Also, there is a bunch of configuration options that can be used
to fine-tune HTTP monitoring. See next section for more details.

### Configuration properties for HTTP monitoring

This section describes options for standard HTTP monitoring elements reported as JMX beans.


Settings for HTTP statistics:

* `http.stats = yes` - monitor HTTP statistis;

* `http.stats.congestion = yes` - monitor congestion on HTTP processing (must have `http.stats = yes` in order to work correctly);

* `http.stats.mbean = zorka:type=ZorkaStats,name=HttpStats` - object name of mbean that will store HTTP processing statistics;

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

* `http.param.maxlen = 256` - maximum length of single HTTP parameter - parameter will be truncated if longer;


Settings for processing of HTTP cookies:

* `http.cookies` - whenever HTTP cookies should be processed; defaults to the value of `http.trace`;

* `http.cookies.exclude` - comma-separated list of omitted HTTP cookie names (exact names or regular
expressions when starting with `~`);

* `http.cookies.include` - comma-separated list of HTTP cookies to be collected by tracer (exact names or regular
expressions starting with `~`); if this option is used, only cookies from this list will be collected and remaining
ones will be dropped;

* `http.cookies.iprefix`, `http.cookies.oprefix` - input and output cookies prefixes in tracer data;

* `http.cookie.maxlen = 128` - maximum length of a single HTTP cookie - cookie will be truncated if longer;


Settings for HTTP headers processing:

* `http.headers` - whenever HTTP headers should be processed; defaults to the value of `http.trace`;

* `http.headers.exclude` - comma-separated list of omitted HTTP headers names (exact names or regular
expressions when starting with `~`; names match case-insensitively);

* `http.headers.include` - comma-separated list of HTTP headers to be collected by tracer (exact names or regular
expressions starting with `~`; names match case-insensitively); if this option is used, only headers from this
list will be collected and remaining ones will be dropped;

* `http.headers.iprefix`, `http.headers.oprefix` - input and output headers prefixes in tracer data;

* `http.headers.maxlen = 256` - maximum length of a single HTTP header - header will be truncated if longer;


### Tagging and classifying HTTP requests

Zorka agent can separate incoming HTTP requests and keep separate statistics for various parts of web application.
Administrator can add arbitrary number of rules assigning URIs to tags, option enabling tagging and default tag for
requests that do not match any rule. The following options are used to enable filtering:

* `http.tags = yes` - enables tagging;

* `http.tags.0 = MY_DEFAULT_TAG` - default tag (for all requests that don't match any of defined rules);

* `http.tags.<n> = MY_TAG` - where `<n>` is rule number - tag name used to statistics collection;

* `http.tags.<n>.uri = uri-regex` - regular expression that will be used to match HTTP requests;

Numbers should be consecutive and start with 1. Collected statistics will be available using the following queries:
 
* `http.discovery["byTag", "MY_VAR"]` - zabbix discovery of all tags; tag name will be stored as variable `{#MY_VAR}`;
 
* `http.calls["byTag", "MY_TAG"]`, `http.errors["byTag", "MY_TAG"]`, `http.peak["byTag", "MY_TAG"]`, 
`http.threads["byTag", "MY_TAG"]`, `http.avg5["byTag", "MY_TAG"]`, `http.avg15["byTag", "MY_TAG"]` - all usual counters;
substitute `"MY_TAG"` with appropiate tag name;

### Zabbix templates

There is one universal zabbix template for HTTP processing which will work on all application servers for which
instrumentation of HTTP requests is supported. It monitors number of requests/errors, request handling time averages,
peak request handling time and contention (max number of threads handling HTTP requests simultaneously.

* `Template_Zorka_HTTP.xml` - template for HTTP monitoring;

