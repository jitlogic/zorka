---
layout: docs
title: "Configuring and Tuning Tracer"
short: "Tracer"
comment: "configuring and tuning tracer"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 110
---
 
Tracer is disabled by default as it might impact application performance, thus has to be tuned carefuly. In order to
enable tracing, put `tracer = yes` option into `zorka.properties` file and configure some output (local file or remote
collector) using `tracer.file = yes` or `tracer.net = yes` and `tracer.net.addr = 1.2.3.4` options.

Most useful global tracer tunables are `tracer.min.trace.time`, `tracer.min.method.time` and `tracer.max.trace.records`.
See reference documentation below for more details.


### Tracing Distributed Systems

Adding `tracer.distributed = yes` configuration property enables distributed tracer mode. In this mode agent will
maintain additional information that bind traces from individual systems so that interactions between systems can
be inferred and navigable via Zico UI. This feature is available in zorka 1.90.3 or newer and currently supports
most most of HTTP servers, some HTTP client libraries and ActiveMQ/JMS transport. 

Distributed tracing can be used with not only with ZICO collector but also with Zipkin and Jaeger, so in environments
where microservices coexist with legacy monolithic applications it is possible to trace across microservice-legacy barrier
without modifying legacy applications. 

Zorka supports several context propagation schemes, proper scheme can be selected by setting `tracer.propagation` property:

* `zipkin` - zipkin context propagation scheme (`x-b3-*` headers);

* `jaeger` - native jaeger context propagation scheme;

* `w3c` - W3C context propagation scheme (experimental, as W3C standard is not final yet);

When an outgoing request or message already carries a trace context (the application or a library put a
`traceparent`, `b3`, `x-b3-*` or `uber-trace-id` header there), the agent keeps it unchanged and does not add its own
headers; the trace and span ids of that context are recorded as links in the `zorka.links` attribute of the span.
The agent's own traffic (sending traces to Zico, Zipkin or Zabbix, Prometheus push, the agent's HTTP service) is
never traced.

### Tracer tuner

Zorka 1.90.04 has tracer self-tuning feature implemented. It is enabled by default, in order to enable tracer tuning,
set `tracer.tuner` property to `yes`. Tracer tuner will automatically detect often called short methods and will
automatically exclude them from tracing.  

#### Trace exclusion files

Tracer exclusions are persistent between restarts -- all newly excluded methods are also added to `tuner/_log.ztx` 
file and will be excluded at every subsequent application restart. In addition to that another files can be placed
in this directory. When filename starts with `_` and ends with `ztx`, it will be loaded automatically at startup time.
All files in named after java package (eg. `org.springframework.ztx`) will be loaded when classes belonging to such
package are detected. There is also a set of `.ztx` files embedded into agent jar as resources (`com/jitlogic/zorka/ztx/*.ztx`).  
All these files will be automatically scanned and loaded when needed. Files in `tuner/` directory will override files
embedded in agent jar. It is possible to disable automatic scanning for those files by setting `tracer.tuner.ztx.scan`
to `no`.

ZTX files are line based and contain exact package names, class names, method names and method signatures of methods to
be excluded. Example fragment:

```
test.myapp|SomeClass|myMethod|()V
test.otherapp
 OtherClass
  someMethod|()V
  otherMethod|(II)I
 AnotherClass
  yetAnotherMethod
   ()V
   (II)I
```

There are two forms: one-liners containing package, class, method and signature separated using `|` character.
Second is a multiline form prefixed by space characters that is useful when there are many classes in the same package,
many methods in the same class or many variants of the same method. An entry excludes only the method it names, with
that signature: the other methods of the class are still traced. To exclude a whole class or package use the
`tracer.exclude` setting (see section Manual tuning below). Normally it is not recommended to edit those files
manually: generating `_log.ztx` on real workloads and moving exclusions to appropriate files using ztx manipulation tool
embedded in `zorka.jar`:

```
$ java -jar zorka.jar ztx -o output.ztx [ -f f1.ztx ] [ -f f2.ztx ] [ -i package.incl ] [ -x package.excl ] ...
```

The following arguments are here:

* `ztx` - mandatory ZTX manipulation command;

* `-o output.ztx` - mandatory output file path (old file will be overwritten);

* `-f file.ztx` - input file path; this option can be repeated many times;

* `-i package.incl` - package names to be included (merged from all input files and written to output);

* `-x package.excl` - package names to be excluded;

Note that `ztx` command tries to save results in as compact form as possible, so it prefers multiline form where it is
suitable.


#### Tuning the tuner

Tuner has some configuration settings that affect tuner itself, for example: 

```
tracer.tuner.ranks = 1023
tracer.tuner.max.items = 500
tracer.tuner.max.ratio = 80
tracer.tuner.min.calls = 80000
tracer.tuner.min.rank = 5000
tracer.tuner.interval = 30000
tracer.tuner.handover.interval = 30000
tracer.tuner.handover.min.calls = 1024
```

In order to explain meaning of above variables, it is necessary to know how tracer tuner works internally.
Tuner is split into two parts. First one is part or tracer itself and is responsible for collecting per method call
frequencies, long calls and errors and translates it into ranks. Per-method ranks are periodically sent to tracer tuner
subsystem that aggregates data from all threads, maintains rank list of most frequently called methods and possibly
sends some top items from this list to reinstrumentation.

Each thread keeps the ranks of its own calls in a table and hands them over to the tuner:

* when the outermost Span on it ends (Local Tracer only; the Streaming Tracer does not hand over at the end of a Span);
* at a traced call, when more than `tracer.tuner.handover.interval` milliseconds (default 30000) passed since its last
  hand-over and it made more than `tracer.tuner.handover.min.calls` traced calls (default 1024) since then;
* when its rank table is full.

The tuner collects the tables handed over and processes them in batches: at most 250 ms after the first one, or as soon as
a quarter of its queue (`tracer.tuner.qlen`, default 4096 tables) is filled. Tables that find the queue full are dropped
and counted as `TunerDrops`.

A thread on which no Span ever begins (client I/O, heartbeat or event loop threads, for example) depends on the last two,
so with a low call rate its hot methods are excluded late or never. `tracer.tuner.interval`, `tracer.tuner.min.calls`
and `tracer.tuner.min.rank` apply only to ranks that have already been handed over. Short tuning runs should lower
both `tracer.tuner.handover.interval` and `tracer.tuner.handover.min.calls`. Both are read when the agent starts.

Rank table is limited in size and controlled by `tracer.tuner.ranks` parameter. In each cycle the tuner looks at no more
than `tracer.tuner.max.items` methods from the top of the rank list and excludes those whose rank exceeds
`tracer.tuner.min.rank`. It stops after the method with which the ranks of the methods excluded in this cycle exceed
`tracer.tuner.max.ratio` percent of the calls of the cycle. That method is still excluded, so with a ratio of 0 a cycle
excludes at most one method. The remaining methods wait for the next cycles, which rank anew. Tracer exclusions are activated only
when the total number of calls registered since the last cycle is at least `tracer.tuner.min.calls`. Tuning cycles are
activated when new data comes and time since last exceeds `tracer.tuner.interval` milliseconds.

A method with a Probe is always traced (with the tracer on), whatever the tracer exclusions say. The tuner therefore
neither ranks nor excludes such methods, so they are not on its rank list or in `_log.ztx`.


### Manual tuning

'Note:' zorka agent 1.90.04 and newer have automated tuning feature that makes manual tuning less necessary. Manual
exclusion mechanism remains (it is useful in many cases): exclusions of popular libraries and frameworks are embedded in
agent jar as `.ztx` files (see section Embedded exclusion files below) and administrator can add
own exclusions using `tracer.exclude` setting, `.ztx` files in `tuner/` directory or an Extension.

Contrary to many other (but not all) tracing tools with bytecode instrumentation that instrument only application classes
and selected framework/appserver packages, zorka agent uses 'all inclusive' approach - it tries to instrument all classes
except for explicitly excluded ones. This incurs more overhead (as more methods are instrumented) but as it also traces
application server classes, it is often useful for debugging lower-level problems (among others application server
related ones) and also provides good information on how application server and underlying frameworks/libraries work.
As tracer potentially touches every class in monitored application, it has to be properly tuned and tested in order to
avoid impact on performance of monitored application.

Tracer tuning means excluding classes/methods that are known to be 'hot' but predictable. For example: when parsing XML
data instrumenting methods that handle individual characters does not make sense. The same with graphics processing and
other algorithms containing 'hot spots'.

First thing administrator should do is to identify libraries and frameworks used by monitored application. There is a
bunch of `.ztx` files embedded in zorka agent that contain proper exclusions for popular libraries and application
frameworks. They are loaded automatically when classes of such libraries are detected, so nothing needs to be
configured. For description of those files see last section of this page.

Example configuration can look like this (excerpts):

    tracer = yes
    tracer.net = yes
    tracer.net.addr = <ip-address-of-zico-server>

    # temporary for debugging purposes
    tracer.min.trace.time = 0

    zorka.hostname = my.host


Now that tracer is enabled, it is time to run traced application for the first time. In order to be able to
assess if there are any other things to exclude, collecting all traces (not just suspect ones) might be useful. It can
be done by temporarily adding the following property to `zorka.properties`:

    tracer.min.trace.time = 0

Now after starting application and clicking through some of its functionalities, new some records should appear in
zico console. The most interesting column in trace list is now `Calls` column that indicates number of instrumented
methods tracer went through. Tuning goal is now to keep this number low enough for most requests - for interactive work
preferably below 500000, ideally below 100000. Time overhead of every instrumented
method varies depending on machine application is running on. On Sandy Bridge desktops it takes around 70 nanoseconds
per traced method call, on modern Xeon E5 - around 120 nanoseconds per call (yes, big servers are actually slower per
thread than desktops due to NUMA), 200 nanoseconds on Opteron 6100 CPUs and old (Core2-based) Xeons. This means that for
example on Xeon server zorka will add around 100 milliseconds for every 850000 calls it goes through. In our 'ideal' case
of 100000 calls in well tuned tracer, agent adds around 1 millisecond to request processing on modern Xeon machine which
translates to 1% overhead for 100ms requests and 0.1% overhead for requests taking 1 second to execute. Note that for
batch processing and other tasks taking long these requirements can be much less stringent.

If there are requests that exceed acceptable number of calls, additional tuning needs to be done. First, agent needs to be
switched into mode there it records all method calls, not only important ones. This can be done by adding two additional
settings to `zorka.properties`:

    tracer.min.method.time = 0
    tracer.max.trace.records = 131072

First setting will set minimum method execution time to 0, which effectively will force all methods to be saved (in
default setting methods that took shorter than 0.25ms will be dropped). Note that this setting is counted in nanoseconds,
so 250000 will ensure 0.25ms and 1000000 means 1 millisecond. Second setting will change limit of methods registered in
single trace. This limit prevents agent from overwhelming application memory with huge traces. Default limit is 4096
records but for debugging purposes it can be set as much as memory allows, even a million or more. Note that in order
to ensure O(1) complexity and avoid pointer chasing, agent uses simplified algorithm and does not enforce this limit
very strcitly - it might differ by several dozen in some cases, so there is no need to panic when limit is 4096 but there
are traces that have 4100 or 4120 records.

Now with agent configured in such way, it's time to restart application (or reload agent configuration with `zorka.reload[]`)
and do some test once again. After spotting suspect traces in collector, right click on such trace and select `Method call stats`
from context menu. Method call histogram wil show up with most frequently called methods on the beginning of it. First
administrator should do is to look if those methods are already excluded in some `.ztx` file embedded in zorka agent.
If so, nothing more can be done there. If not, exclusions for monitored application should be added using `tracer.exclude`
setting in `zorka.properties`, for example:

    tracer.exclude = my.app.SomeClass/someMethod, my.app.OtherClass, my.app.some.package.**

Above example contains three example exlusion rules: first one excludes specific method of a specific class, second one excludes whole class
and third one - whole packages. Exclusions can also be put into a `.ztx` file in `tuner/` directory (see
section Trace exclusion files above) or provided by an Extension. When excluding classes from tracing
it is important to not overshoot as exclusions create 'blind spots' in
tracing: no errors nor performance information will be extracted from non-instrumented classes.

JDK dynamic proxies (`$ProxyN` classes in any package, e.g. `jdk.proxy2.$Proxy17`) and generated reflection accessors (`jdk.internal.reflect.GeneratedMethodAccessorN` and similar) are excluded by default: their numbers change from run to run, so they are not listed in `.ztx` files. `tracer.include` can bring them back. `jdk.internal.misc.CarrierThread` is excluded by default too, as a whole class: tracing it can deadlock virtual threads.

__Note:__ when excluding classes from commonly known libraries or frameworks it is strongly recommended to report such cases as bugs
in [Zorka issue tracker on Github](https://github.com/jitlogic/zorka/issues), to these can be incorporated into future versions of agent.

### Tracer settings

 With no configuration, agent has fairly limited capabilities as most of its functionality is provided by Modules.
 Modules for popular servers and libraries are built into agent (see [Built-in Modules](modules.md)) and use
 configuration parameters that can be set in `zorka.properties` file. Tracer settings are mainly used by those Modules.

 Some configuration parameters are used across many Modules (and some are even used by agent core):

 * `tracer` - enables or disables method call tracing; Modules add their traces only if it is enabled;

Configuring trace collection in local files:

 * `tracer.file = yes` - enable or disable storing traces in local files;

 * `tracer.file.path = ${zorka.log.dir}/trace.trc` - path to tracer files;

 * `tracer.file.fnum = 8` - number of archive files (trace files are rotated to keep local filesystem from overflow);

 * `tracer.file.size = 128M` - maximum size of single trace file;

 * `tracer.file.compress = yes` - enables or disables gzip compression for trace files;

Controlling trace submission to network collector:

 * `tracer.net = no` - enable or disable remote trace submission;

 * `tracer.net.addr = 127.0.0.1` - network collector address (IP address or host name);

 * `tracer.net.port = 8640` - netwok collector port;

 * `tracer.net.host = ${zorka.hostname}` - name agent will advertise itself to network collector;

 * `tracer.net.pass = changeme` - passphrase used to authenticate agent in the collector;

 * `tracer.net.http.qlen = 4096` - length of the queue of trace records that wait for the thread sending them to the
   collector (zico). A record that finds it full is dropped (at once on a virtual thread, after waiting up to 1 ms for
   room on a platform thread), counted in `TracesDropped` and warned about in the agent log once a minute. Raise it
   for bursty asynchronous traffic; lower it to cut the memory cost below. The agent logs the effective value at startup
   (`Trace output queue length (tracer.net.http.qlen): N`). The queue costs memory:

   - each queued trace holds all its records in heap until it is sent, so a queue that stays full (a burst, or zico
     unreachable) costs queue length × trace size;
   - measured: about 7 KiB per trace for small traces (HTTP client calls, the shipped `.ztx` files), about 28.8 MiB for
     a full default queue of 4096;
   - the cost grows with the records per trace (at most `tracer.max.trace.records`), so large traces need much more
     heap than the measurement shows;
   - to lower it, set a smaller `tracer.net.http.qlen` (1024: about 7.2 MiB in the same measurement, but 15–16 % of the
     traces of an 8-thread burst were dropped), or record fewer methods per trace;

 * `tracer.net.http.timeout = 60000` - milliseconds the agent waits for data from the collector (zico) before it gives
   up the request and closes the connection; it also limits how long sending one request may take, when zico stops
   reading; the record is then tried again as after any other error (`tracer.net.http.retries`); 0 waits without a
   limit;

The following tunable parameters alter global behavior for tracer:

 * `tracer.min.method.time` - minimum time method must execute to be included in trace;

 * `tracer.min.trace.time` - minimum time trace must execute to be logged;

 * `tracer.max.trace.records` - maximum number of method execution records to be included in a single trace;

 * `tracer.exception.message.exclude = org.springframework.ai., com.openai.errors., com.anthropic.errors., com.google.genai.errors., org.apereo.cas.client.validation.` -
   comma separated list of class name prefixes of exceptions whose message is not recorded. The default names the
   exceptions of Spring AI and of the provider SDKs it uses, whose messages hold the provider's response, which may quote
   the prompt, and the validation exceptions of the CAS client, whose messages quote the service ticket; it applies to
   them also in an application that uses such a library without Spring AI or Spring Security. A value replaces the
   default, so repeat the prefixes you want to keep; an empty value records every message. Only the class name of the
   exception and of its causes counts (not its superclasses; up to 32 causes, the exception itself included): a wrapper
   of such an exception loses its message too, as wrappers repeat it, and so does its recorded cause. Class, stack trace
   and cause are still recorded, and zico shows the message as `null`, as for any exception without one. This applies
   to the exception of every traced method, in Spans and Async Spans, and to the attribute `exception.message` of
   `http` Spans. Whatever the value and the class, Modules also leave out the message of the exception of some calls
   they hook, and of its causes: a failed CAS validation ([security](../probes/security.md)) and a failed Spring AI
   model call ([ai](../probes/ai.md));

 * `tracer.async.max = 10000` - maximum number of open Async Spans; a Span begun beyond it is not recorded;

 * `tracer.async.timeout = 300000` - time (in milliseconds) after which an open Async Span is forgotten and never
   reported; open streaming server responses are exempt, see `http.stream.timeout` in
   [HTTP server monitoring](../probes/http.server.md), and so are Spring Cloud Task executions, which are kept for up
   to 30 days, see [Probe Group jobs](../probes/jobs.md);

Including and excluding classes and methods for tracing can be configured using `tracer.exclude` and `tracer.include`
configuration properties. Both settings contain comma separated list of patterns:

 * `tracer.exclude = some.pkg.**, 200:other.pkg.**/someMethod` - tracer exclusions;

 * `tracer.include = some.framework.**, 200:other.framework.**/someMethod` - tracer inclusions;

In its most basic form tracer inclusion pattern is ant-like pattern where `*` or `**` masks can be used. Method name
or mask can be added by appending `/someMask*` at the end of pattern. Pattern priority can be adjusted by adding `num:`
at the beginning of pattern. Priority `500` is the default one. Lesser number means higher priority and greater number
means lower priority.

There are some settings for enabling and disabling standard entry points for traces. User can disable specific entry
points in order to exclude specific types of traces from being collected or if user configuration of specific tracer
is being provided. Note that depending on application type some of traces described below will be available.


### Exit of the JVM

With `tracer = yes` the agent sends the traces that are still in the queues of the trace outputs (Zico, Zipkin, Zabbix)
when the JVM exits, normally or by SIGTERM: a shutdown hook, the thread `zorka-exit-flush`, waits until they are sent, 2
seconds at most for all outputs together. So an application that ends right after its work, such as a Spring Cloud Task,
does not lose its last trace. While a collector cannot be reached and traces wait for it, the exit takes up to these 2
seconds longer. Nothing else is done at exit: metrics are not pushed. Two limits: Spans that are still open are not sent,
and a Span that the application ends in a shutdown hook of its own (Spring closes its context in one on SIGTERM) may
come too late, as the JVM runs all hooks at the same time.

### Embedded exclusion files

Exclusions for popular libraries and frameworks that are known to contain 'hot' but predictable methods are embedded
in agent jar as `.ztx` files (directory `com/jitlogic/zorka/ztx/` of `zorka.jar`; source in
`agent/zorka-core/src/main/resources/com/jitlogic/zorka/ztx/`). There is one file per package prefix, named after it,
for example:

* `org.springframework.ztx` - Spring framework and accompanying libraries;

* `org.apache.ztx` and `org.apache.commons.ztx` - libraries maintained by Apache Foundation;

* `com.google.ztx` - libraries maintained by Google;

* `org.hibernate.ztx` - Hibernate ORM;

* `javax.ztx`, `sun.ztx`, `jdk.internal.ztx` - classes of JDK;

The list of embedded files is kept in `pkgs.lst`; when they are loaded and how files in `tuner/` relate to them is
described in Trace exclusion files above. Note that this set will grow and be reorganized depending on new cases and
knowledge obtained when instrumenting new applications and frameworks.

