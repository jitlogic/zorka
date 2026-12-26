Zorka 3.0.0 (unreleased)
------------------------

* one repository and Maven build for the agent, the shared libraries and zico (`agent/`, `shared/`, `backend/`;
  zico was the zico-spring repository);
* built and tested on JDK 21 with `./mvnw verify`; agent classes are still Java 8 bytecode;
* every module is `com.jitlogic.zorka` at 3.0.0-SNAPSHOT (zico modules moved from `com.jitlogic.zico`, Java
  packages unchanged);
* zico uses zorka-common from the build (no vendored jar);
* BeanShell removed: the interpreter, the `.bsh` scripts (including `sample.bsh`, which the sample Extension replaces), the
  script functions of `ZorkaLib` (`require`, `loadScript`, `listLoadedScripts`, `allow`, ...) and the script loading
  code; the agent jar no longer bundles BeanShell; script functions over Zabbix (e.g. `2+3`, `zorka.require[...]`) are
  gone and answer `ZBX_NOTSUPPORTED`; `zorka.allow` (the allowlist of script functions callable over Zabbix) is removed;
* migration: replace `scripts = a.bsh, b.bsh` with `modules = a, b` (Module ids are the old script paths without `.bsh`)
  and `auto.<prefix> = x.bsh` with `auto.<prefix> = x`; the keys `scripts`, `scripts.auto` and `zorka.scripts.dir`,
  `auto.<prefix>` rules naming a `.bsh` script and `.bsh` files in the scripts directory are ignored with one warning
  each; custom scripts have to be rewritten as Extensions;
* new configuration keys: `modules` (comma list of Module ids created at start, default `init`) and `modules.auto`
  (default yes, enables Module Triggers) replace `scripts` and `scripts.auto`; `auto.<prefix> = <module id>` adds or
  overrides a Module Trigger (the built-in rules are compiled into the agent now, not listed in `zorka.properties`);
  `extensions`, `zorka.ext.dir` (default `$ZORKA_HOME/ext`), `ext.<id>.policy = strict|warn` and `ext.error.limit`
  (default 100, 0 = never) configure Extensions;
* a `$` or a backslash in a substituted configuration value or default (`${&prop}`, `${@sysprop}`, `${$ENV}`) is taken
  as it is (it was lost or raised an error); a backslash doubled to work around this now stays doubled;
* the default in `${name:default}` is everything after the first colon, so a URL, a `host:port` or a Windows path
  can be a default (it was cut at its second colon), and it may be empty (this raised an error);
* an integer setting too large for an int (e.g. `99999999999`) gets its default, as a value that is not a number does,
  instead of raising an error (e.g. `tracer.net.http.timeout`, `tracer.net.http.retries`);
* agent Modules replace the BSH scripts: `init`, `jvm`, `zabbix`, `tracer`, `metrics`, `http`, `sql`, `jdbc/*`, `libs/*`,
  `apache/*`, `servers/*` and the rest of the built-in catalog, created by Module Triggers (class name prefixes) or by
  `modules`; the default configuration is `modules = init` and `modules.auto = yes`; `docs/install/common/modules.md`
  lists them all;
* dropped without a replacement (with their Zabbix templates and installation pages): the Modules `servers/was`,
  `servers/jboss7`, `servers/jboss`, `servers/jetty6`, `servers/alfresco`, `libs/flex`, `libs/spring3` (Spring 3) and
  `apache/axis` (Axis 1; Axis 2 stays), and the rules `apps/muleesb`, `wso2/carbon` and `wso2/esb`, which named no
  existing script; the Jersey trigger `auto.org.org.glassfish.jersey` had a typo and fires on `org.glassfish.jersey`
  now; the GlassFish trigger `auto.org.glassfish` is dropped (it also fired on plain Grizzly and Jersey apps),
  `servers/glassfish` is created by `com.sun.enterprise`;
* agent attributes of Modules always carry `local.pid` and `local.host` (before only with `zorka.mbs.autoregister`);
  the counters of `AgentDiagnostics` after the removed `NAGIOS_*` ones are renumbered (down by three);
* Nagios leftovers removed: the unused NRPE agent base class, the installation page and the Diagnostic MBean attributes
  `NagiosRequests`, `NagiosErrors` and `NagiosTime` (`zorka:type=ZorkaStats,name=Diagnostic`);
* removed: the settings `zorka.https` and `zorka.https.*` of a second built-in server, which never opened a port; one
  warning names the keys still configured; for TLS on `/metrics` use `zorka.http = yes` and `zorka.http.tls = yes` with
  `zorka.http.keystore` and `zorka.http.keystore.pass`;
* new `java -jar zorka.jar ext-check <jar>`: checks an Extension jar against the Policy Check;
* Extensions: jars in `zorka.ext.dir` listed in `extensions` load in their own class loader after the Policy Check
  (`ext.<id>.policy = strict|warn`); their errors are contained, and an Extension reaching `ext.error.limit` errors is
  tripped until reload; Extension diagnostics are the Zabbix Key `zorka.extensions[]`, the counter `ExtErrors`
  (`EXT_ERRORS`) and the `ZorkaControl` attributes `Extensions` and `ModuleErrors` (errors per Module, built-in Modules
  included);
* sample Extension `zorka-ext-sample` (`sample.request` span attribute, `sample.requests` key; takes over from `sample.bsh`)
  and `zorka-ext-testkit` for testing Extension Modules against the real agent core without instrumentation;
* Zabbix Keys: Zabbix queries call `@ZabbixKey` methods of the agent and its Modules (no expressions and no nested
  calls; arguments are quoted strings or raw tokens converted to the parameter type); core keys `zorka.jmx`,
  `zorka.rate`, `zorka.version`, `zorka.reload`, `perfmon.threadRankCpu`, `perfmon.threadRankName`, `zabbix.discovery`,
  `zabbix.advertise`; an unknown key, a key of a Module that does not exist and key errors reply `ZBX_NOTSUPPORTED` with
  a reason (`unknown key`, `wrong number of arguments`, ...);
* active Zabbix items whose key is unknown, malformed or fails (or returns nothing) are reported to the server as not
  supported, with the error message as the value (they used to get no data at all);
* the Zabbix active agent survives a bad active check reply (connection closed early, over `zabbix.active.message.size`,
  truncated, not JSON or nested deeper than 64 levels): the `zabbix.active` thread no longer dies, a truncated reply no
  longer exhausts the application's heap or stack, the scheduled checks keep running and the agent asks again after
  `zabbix.active.check.interval`; an item dropped by one reply is scheduled again when a later one lists it; a server
  that accepts the connection and never answers is given up after 30 s, both for active checks and for sending results
  (they stay queued for the next run); results dropped from a full cache while the sender waits for its reply no longer
  make it discard results it never sent;
* a Zabbix server reply without the `ZBXD` header, to an active check request or to agent data (sent results), is read in
  full, up to `zabbix.active.message.size` (it used to be cut to its first 5 bytes, so results that such a server had
  accepted stayed queued and were sent again);
* active Zabbix item update intervals with a time suffix (`30s`, `5m`, `2h`, `1d`, `1w`) are read; an item without a
  key or a usable interval is skipped with a warning (it used to keep the items after it from being scheduled); an empty
  item `{}` is skipped too and no longer drops the whole reply;
* the Zabbix active and passive agents and the Zabbix trace output read and write UTF-8, so items with non-ASCII keys
  and values work; the Zabbix trapper and the metric outputs (InfluxDB, OpenTSDB, Graphite, the Prometheus push gateway
  and `/metrics`) send UTF-8 too, whatever the platform charset of the application;
* trace strings (attribute values, exception messages, symbols) sent to zico and in Zipkin JSON are UTF-8 whatever the
  platform charset of the application;
* the InfluxDB user, password and database may hold any character (in `zorka.properties`, write a non-ASCII character
  as `\uXXXX`, because the file is read as ISO-8859-1; `ENC:` values are ASCII and not affected); an `ENC:` password with
  non-ASCII characters that was encrypted on a platform with a charset other than UTF-8 must be encrypted again;
* at the default log level the values of the URL parameters of the HTTP metric outputs, among them the InfluxDB password,
  no longer appear in the agent log; at `DEBUG` the agent still logs whole HTTP requests, password included;
* configured URLs of the HTTP outputs and requests to the agent's HTTP server may hold every character RFC 3986 allows in
  a path or a query (e.g. `/write?db=my.db`); such a URL was refused as invalid, such a request answered with 400;
* a request to the agent's HTTP server with a path of some 3000 characters or more is answered (it used to close the
  connection without an answer, with a `StackOverflowError` on `stderr`), and so are long paths in configured URLs;
* new key `tracer.exception.message.exclude`: exceptions of Spring AI and of its provider SDKs, the CAS client's
  validation exceptions (the default) and their wrappers are recorded without their message, which may quote the prompt
  or the service ticket; the exception of a failed CAS validation or hooked Spring AI model call has no message in any
  record, whatever its class;
* the Graphite output sends its data again (its thread died on the first push);
* bundled Zabbix templates: removed those of dropped Modules (JBoss 4-7, WildFly, WebSphere, Mule ESB, Flex, CAS) and
  items that never worked (`http.sla`, `sql.avg1`, the audit and trapper-only log templates); `http.avg15` fixed in the
  HTTP multi template; a unit test resolves every item key of the remaining templates against the Module keys;
* `${...}` paths and attribute lookups no longer fail on inaccessible members on JDK 16+ (null and one warning) and
  cache their lookups;
* lookups on a JMX table (`TabularData`, e.g. `SystemProperties` of `java.lang:type=Runtime`) give the row for its key
  and then its columns (they gave null, or an error when a table that is not a `Map` had no such row); a row or column
  that is not there gives null and no longer costs a query its other results;
* Modules `init`, `jvm`, `zabbix`, `tracer` and `metrics` stop what they start (Zabbix listeners, hiccup meter,
  thread monitor, tracer and metrics outputs, `/metrics`) on reload: no more duplicates after `zorka.reload[]`;
* metrics outputs carry `local.pid` and `local.host` labels (drop them with `metrics.attr.exclude`);
* `tracer.propagation = jaeger` works (it aborted `tracer.bsh`);
* traces continued from a 64-bit trace id reach zico (they were sent without `X-Zorka-Trace-ID` and rejected), and
  128-bit trace ids with a zero upper half are continued (a new trace was started);
* `traceparent` is written with a 32-digit trace id also when its lower half is zero (it had 16 digits and receivers
  rejected it, so the trace broke at the next service);
* LDAP searches with filter arguments (`InitialDirContext.search(String, String, Object[], SearchControls)`) record
  the formatted filter as `db.statement` (it went to an attribute `FILTER`);
* the agent's HTTP server (`/metrics`) answers again after `zorka.reload[]`, with the reloaded settings (it stayed
  stopped until the JVM restarted); a reload closes the open connections of the built-in HTTP server, so clients
  connect again, and a response still being sent is cut off;
* `zorka.reload[]` applies a changed `zabbix.tls` and `zabbix.server.addr` to the Zabbix agents: with TLS turned off the
  passive agent speaks plain text again (the port stayed on TLS until the JVM restarted), and the active agent follows
  `zabbix.server.addr` when `zabbix.active.server.addr` is unset (it kept the address it started with);
* a reload keeps the Zabbix address it has, and says so in the log, when the new one is unusable: the active agent's
  server (host and port) when its name does not resolve or its port is not a number (a changed port was taken with the
  old host, and a port that is not a number ended the agent's thread), `zabbix.listen.addr`, and an entry of
  `zabbix.server.addr` still in the setting whose name no longer resolves (the passive agent refused that server);
* the Zabbix active agent works with a list in `zabbix.server.addr` (it took the list for one host name and its thread
  died with a `NullPointerException`): with `zabbix.active.server.addr` unset it sends active checks to the first address
  of the list that is not the local machine, or to the first one when all are. An address it cannot use (a name that does
  not resolve, a bad port) no longer ends the thread or keeps the Module from starting: it is logged once, with the
  reason. A name that does not resolve is tried again every `zabbix.active.check.interval`; a bad port waits for a
  reload. IPv6 addresses work (`::1`, `[2001:db8::5]:10052`);
* `zabbix.server.port` (environment variable `ZORKA_ZABBIX_SERVER_PORT`) is the port of the Zabbix server for the active
  agent, for addresses given without one. It was ignored and 10051 was used: **a value that is set now takes effect**;
* clients of the agent's HTTP server no longer block Zabbix keys (they ran on the same threads) or, by keeping
  connections open, each other: it serves 8 connections at once; with more open it closes those whose client has sent
  or taken nothing for a second, the longest first, and the others wait for a thread (`zorka.req.queue` of them, and
  `zorka.req.threads` more). It closes a connection after about 30 s without a request, with an unfinished one or with
  a response the client has not taken;
* the passive Zabbix agent closes a connection whose request does not arrive whole within 30 s (3 s while other requests
  wait for a thread): `zorka.req.threads` such connections stopped every Zabbix key for as long as they stayed open. From
  then on it has `zorka.req.timeout` + 30 s to wait for a thread, evaluate the key and have its answer taken, or it is
  closed as well. A reload closes connections still without a request;
* the agent's HTTP server (e.g. Prometheus `/metrics`) sent malformed responses after the first one on a kept-alive
  connection (a 404 had no `Content-Length` and never ended its headers, so clients waited for the read timeout);
  every response on a connection is complete now, and a 404 has its reason phrase;
* the agent's HTTP server answers a malformed request with 400 and a handler error with 500 (it dropped the
  connection), and it honours a client's `Connection: close` and HTTP/1.0 without keep-alive;
* the agent's HTTP server answers a request or header line over 32 KiB with 400 (it was 500, with an error and a stack
  trace in the agent log);
* the agent's HTTP server answers a request whose header lines add up to more than 64 KiB, or whose chunked body adds up
  to more than 8 MiB, with 400 (both were read into the heap without a limit);
* the agent's HTTP server and client read a chunked message to its end, trailer included (the next request on a kept-alive
  connection got no answer, and the client sent its request again), and refuse a body cut short (it was padded with
  zeros);
* they also refuse a signed `Content-Length` or chunk size and chunk data not followed by an empty line, ignore
  whitespace after a header value, and read no body of a 1xx, 204 or 304 response;
* the agent's HTTP client reads a response body that ends with the connection (no `Content-Length` and no
  `Transfer-Encoding`, an empty `Transfer-Encoding` or one that is only commas counting as none; the error text of such
  a server was logged as `null`), and the agent's HTTP server and client refuse a message with different `Content-Length`
  headers (the last one won);
* the agent's HTTP server and client refuse a message with a transfer coding other than `chunked` (it was accepted
  without its body, and the body was then read as the next message);
* the agent's HTTP server and client accept a header with an empty value (`X-E:`): the server answered 400 to such a
  request, and the client took such a response for a failed call and sent its request again;
* the agent's HTTP server and client refuse a message cut short inside its headers (the client took such a response for
  a successful call);
* the agent's HTTP client connects again after a response with `Connection: close`, or HTTP/1.0 without keep-alive (it
  sent its next request on the old connection, which failed and was retried);
* the agent's HTTP server answers `HEAD` without a body, and sends none with a 204 or 304 either (the body stayed in front
  of the next answer on a kept-alive connection); the agent's HTTP client does not wait for the body of an answer to
  `HEAD`;
* the agent's HTTP client skips interim responses (`100`, `102`, `103`): it took them for the answer, and each later call on
  the connection got the answer to the one before;
* the agent's HTTP client sends a request again only if no byte of the response was read (after a response cut short
  or malformed it sent the request up to 3 times, so an output could deliver its data more than once), and opens no
  connection after giving up;
* the agent's HTTP client gives up a server that accepts the connection and never answers (it waited forever, and the
  output sent nothing more): after 30 s, for the trace output after `tracer.net.http.timeout` (default 60 s), which had
  no effect;
* the agent's HTTP client and the Graphite output also give up a server that accepts the connection and stops reading
  (the output sent nothing more): sending one request may take as long as the wait for an answer, sending one Graphite
  message `graphite.timeout` (default 30 s), which had no effect; closing a TLS connection after an answer may take as
  long as the wait for an answer, too (the answer is not lost);
* zico no longer stores a trace twice when the agent sends it again after a lost reply (the same trace id and Span ids
  as the last trace stored for that agent session);
* zico's files Store no longer keeps part of a trace whose write failed (e.g. disk full), which was stored again when the
  agent sent the trace again, and it runs retention after a failed write too, so that a full disk can clear;
* a failed write of zico's files Store no longer leaves an empty segment behind (one more for each trace sent again
  while the disk was full), nor, with `compress: gzip`, an open file;
* Modules `http`, `apache/catalina` and `apache/tomcat`: generic servlets record `STATUS`/`USER` (status, user and error
  marking work), `REDIRECT` is set, outgoing catalina headers keep their first value, `http.headers.include`/`.maxlen`
  apply; `http.sla` is gone;
* the MBean based Zabbix keys of Module `apache/tomcat` are removed: `tomcat.thread_util`, `tomcat.servlet.discovery`,
  `.requests`, `.errors`, `.time`, `.peak`, `tomcat.jsp.discovery`, `.count`, `.reloads`; thread utilisation is
  `tomcat.threads.busy` over `tomcat.threads.limit`, request figures are the family `http.server`, and the JSP statistics
  have no replacement;
* header names in `http.headers.include` match case-insensitively (plain names and `~regex`); parameters, cookies and
  other filters stay case-sensitive; the key `http.headers.exclude` is obsolete (ignored with one warning: use
  `http.headers.include`);
* Modules `servers/undertow`, `servers/jetty` and `servers/grizzly`: undertow records request and response header
  attributes and dtrace context headers (header names were never resolved), sets `REDIRECT`, and applies
  `http.headers.include`/`.maxlen`;
* fixed in the web service Modules (`soap`, `rest`, `apache/cxf`, `apache/axis2`, `libs/jersey`): Jersey traces carried the
  literal `SERVICE` as `rest.service`; Axis2 took the service name only with `soap.fetch.xml.in` and captured the SOAP
  envelope regardless of it; CXF SOAP/REST server traces ignored `soap.trace.time`/`rest.trace.time` (milliseconds taken
  as nanoseconds);
* removed from the web service Modules: unused CXF XML capture code and the keys without effect `soap.fetch.xml.out`,
  `soap.fetch.xml.limit`, `rest.fetch.args`, `rest.fetch.limit`;
* Modules `sql` and `jdbc/*` (db2, h2, jtds, mssql, mysql, oracle, pgsql, wasjdbc): H2 2.x prepared statements report
  `db.statement` (it was `null`); the Zabbix key `sql.threads` and the setting `sql.stats.congestion` are removed (nothing
  counted SQL threads, so the key always returned 0, and the setting had no effect);
* Spring Modules `libs/spring`, `libs/spring5` and `apache/httpclient`: with distributed tracing `RestTemplate`
  requests now carry the trace context headers (`libs/spring5.bsh` never added them), `mvcRenders` stats are keyed by
  handler bean type (were all under `null`), repeated httpclient header names keep their first value in the header
  attributes, and `spring.version` is obsolete (the agent ignores it with one warning, and the Spring 5 hooks are
  always registered; Spring 3 support is dropped);
* Modules `ejb`, `servers/jbossejb`, `servers/wls` and `servers/glassfish`: the Zabbix keys `ejb.threads`, `ejb.avg5` and
  `ejb.avg15` work (they used undefined variables, and `ejb.threads` returned nothing); EJB calls on JBoss EJB3,
  WebLogic and GlassFish fill the per-method statistics, the EJB tags and the `ejb.params.include.beans`/`.exclude.beans`
  filter (the script never set `CLASS` and `METHOD` there);
* Module `jms` with `jms.fetch.map`: it records the map message values now (the `!=` filter in front of the copy
  passed no message, in the script too), and a `byte[]` value is hex of its first 64 bytes, `...` when longer (an
  `AttrCopy` rule for every Module; the script would have written the array's identity string); the filter operator `!=`
  on non-numbers (`spy.vcmp(..., "!=", ...)`) no longer behaves as `==`;
* tracer tuner: new keys `tracer.tuner.handover.interval` (ms, default 30000) and `tracer.tuner.handover.min.calls`
  (default 1024) say when a thread hands its method ranks over to the tuner without a Span ending; the call limit was
  1048576, so threads on which no Span begins were tuned late or never;
* tracer tuner: ranks handed over at the end of a trace are processed in batches (at most 250 ms later) instead of waking
  the tuner thread for each trace, and only the used slots of a rank table are read; `tracer.tuner.qlen` is 4096 by
  default (was 1024);
* tracer tuner with `tracer.type=streaming`: the tuner got call times 65536 times too long, so hot short methods were
  never excluded;
* a `.ztx` entry (embedded, in `tuner/`, or written by the tuner) excludes only the method it names; it took the whole
  class out of the tracer, so more methods are traced now;
* tracer tuner: it no longer ranks, excludes or writes to `_log.ztx` methods that have a Probe, which stay traced
  anyway; its first cycles retransformed their classes without any effect;
* installation docs: the audit and traps pages and the slow/error log settings of the HTTP, SQL, EJB, JMS and SOAP
  pages were removed; no agent code implements audit logs, traps or slow/error logs;
* less agent CPU per traced call: cached member lookups of `Dyn` and `${...}` build no key string, trace and span ids
  of trace context headers are read and written without `BigInteger` and `Formatter`, a Probe's record is sized for its
  fields, and attribute names fixed by a Probe are turned into symbol ids once; behaviour is the same;
* less agent CPU per Probe call: a submission reads its thread-local state twice instead of five times, the processor
  chains, the frame stack, logical filters and trace attributes are plain arrays, and property getters of `${...}` and
  `Dyn`, the method of an Async Span and the attribute names of map keys (up to 1024 per Probe) are looked up once;
  behaviour is the same, except that a submission made while no tracer is set no longer throws into the application;
* less agent CPU per message in the `kafka`, `rabbit` and `jms` Probes: messages, headers and connections are read through
  generated glue instead of reflective calls, and type checks by class name are answered once per class; behaviour is
  the same;
* fewer reflective calls and allocations per request in the HTTP Probes (servlet containers, Spring MVC, WebFlux,
  WebClient, body codecs, Undertow): requests, exchanges, messages and headers are read through generated glue, a client
  URL is parsed once, the native request of a reactive message is looked up once, and request registries are asked
  without a weak reference per lookup; behaviour is the same;
* less agent CPU per message and request in the `kafka` and `rabbit` Probes and in the HTTP server Probes: the generated
  glue of an application object is found through a handle that each Probe holds, not looked up on every call; behaviour
  is the same, except that a problem of an application class is reported once also when several threads meet it first;
* Module `apache/camel` for Camel 4 (Probe Group `camel`, key `camel.instrument`, default yes): one `integration` trace per
  exchange in a route, open until the exchange is completed (also on another thread), a sub-Span per endpoint send with
  the URI's scheme only, the redelivery count, the metric `integration.route.duration` and the Zabbix template
  `zorka_camel.yaml`; the Probe `CAMEL_PROCESSOR` is gone: processors are no Spans any more, they show in the Call Tree;
* new Module `spring/cloud` with Probe Group `cloud` (key `cloud.instrument`, default yes): every call of an OpenFeign
  client is one `http` client Span with the Feign interface method in `code.function.name`, over any HTTP client;
* Probe Group `cloud` adds the Spring Cloud Stream binding name (Stream 4.0.5 to 5.1.1, Kafka and Rabbit binders) as
  `stream.binding.name` to the consumer Span of a delivered message and to the `integration` Span of the binder's
  outbound handler;
* Probe Group `cloud` adds the route of Spring Cloud Gateway (WebFlux 4.0.9 to 5.1.1, Server MVC 4.1.9 to 5.1.1) as
  `gateway.route.id` to the server Span of the request, the metric `gateway.route.request.duration` by route id and the
  Zabbix template `zorka_cloud.yaml`;
* new Module `db/cassandra` with Probe Group `cassandra` (key `cassandra.instrument`, default yes): every CQL request of the
  Cassandra java-driver 4.15 to 4.19 (sync, async, reactive) is one `db` Span and one call of
  `db.client.operation.duration`, with the Spring Data Cassandra template method in `spring.data.operation`; bind values
  are attached only with `sql.params = yes`;
* new Module `db/neo4j` with Probe Group `neo4j` (key `neo4j.instrument`, default yes): every Cypher query of the Neo4j
  Java driver 5.13 to 6.3 (sync, async, reactive, transactions) is one `db` Span and one call of
  `db.client.operation.duration`, with the Spring Data Neo4j template method in `spring.data.operation`; parameter values
  are attached only with `sql.params = yes`;
* new method `Spy.fetchOptArg`: fetches an argument that only some of the methods of a SpyDefinition have;
* new Module and Probe Group `jdbc` (switch `jdbc.instrument`) in place of the Modules `sql` and `jdbc/*`, whose ids are
  aliases with one warning: any JDBC driver behind any pool gives one `db` Span and one call of
  `db.client.operation.duration` per execution, batch, commit and rollback, also through pool proxies, now with
  `db.operation.name`, `server.address`, batch size, affected rows and SQL state; `sql.stats`, `sql.stats.mbean`,
  `sql.trace` and `sql.trace.time` are obsolete and the JNDI name of WebSphere data sources is no longer recorded;
* `sql.params = yes` puts the bind values of any JDBC driver on `db` Spans as `db.query.parameter.<key>` (0-based
  index or name; before: PostgreSQL only), 32 values of 256 characters at most;
* new Optional Probe Group `jdbc.rows` (key `jdbc.rows.instrument`, default no): a fetch Span per result set with
  `db.response.returned_rows`, and the counter `db.client.response.returned_rows` (Zabbix family
  `db.client.returned_rows`, template `zorka_db.yaml`);
* new Probe Group `jdbc.pool` (key `jdbc.pool.instrument`, default yes): connections used, idle, maximum, minimum and
  pending, borrow wait time and timeouts of the pools HikariCP, DBCP2, Tomcat JDBC, UCP and Vibur, as
  `db.client.connection.*` (template `zorka_db.yaml`);
* new Probe Group `async` (Module `spring/async`, key `async.instrument`): Spring `@Async` calls (Spring Framework 6.0 to
  7.1) are `async` child Spans of the Span that made them, on any executor and on virtual threads, with the method, the
  executor and the queue wait; `Tracer.resume` and `resumeContext` got options for the queue wait and for a hand-off that
  serves one resume;
* less agent heap: trace records, method ranks and server request state of a request that waits (e.g. on a virtual thread)
  and the symbol registry take about half the memory; traces are the same; fixed a deadlock of virtual threads on JDK 25;
* Probe Group `async` also exports the state of Spring's thread pools (`executor.active`, `executor.pool.size`,
  `executor.pool.max`, `executor.queue`, `executor.completed`; Zabbix family `executor`) and counts rejected tasks
  (`executor.rejected`), by `executor.name`; new Zabbix template `zorka_async.yaml`;
* new Probe Group `logging` (Module `logging`, key `logging.instrument`, default yes): the counter `logging.events` of the
  log events Logback and Log4j2 dispatch, by level, each event once; new Zabbix template `zorka_logging.yaml`;
* new Probe Group `jobs` (Module `spring/scheduling`, key `jobs.instrument`, default yes): every run of a Spring
  `@Scheduled` method, reactive ones included, is one `job` Span and one call of `job.duration`, and sets the new gauge
  `job.last_success.time`; the Zabbix template `zorka_libs-quartz.yaml` is now `zorka_jobs.yaml` and has both families;
* Probe Group `jobs` also covers Spring Batch 5.0 to 6.1 (new Module `spring/batch`): one `job` Span per job run with a
  child Span per step, with status, exit status and the read, write, filter, skip, commit and rollback counts, and the
  new metrics `job.step.duration` and `job.step.items`; zico shows such a Span by `job.step.name`, else `job.name`;
* Probe Group `jobs` also covers Spring Cloud Task 3.0 to 5.1 (new Module `spring/task`): one `job` Span per execution with
  its id (`job.execution.id`) and exit code (`job.exit_code`), and the job metrics; with `tracer = yes` the agent now
  sends the Traces it still holds when the JVM exits, for 2 s at most, so the Span of a one-shot task is not lost;
* new Optional Probe Group `spring.startup` (Module `spring/startup`, key `spring.startup.instrument`, default no): each
  `SpringApplication.run` is one `startup` Span with the Call Tree of the startup, named by `service.name`, with the error
  mark when the startup fails;
* Quartz jobs (Module `libs/quartz`) are in Probe Group `jobs`: the time from the planned to the actual start
  (`job.schedule.delay`, metric and attribute), misfires (`job.misfires`) and `job.last_success.time`; classes that
  implement `Job` through another interface or a superclass are covered; `quartz.trace`, `quartz.trace.time` and
  `quartz.stats` are obsolete (use `jobs.instrument` and `tracer.min.trace.time`); fixed
  `job.quartz.concurrency_disallowed`, which was always `null`, and the text `null` in `job.description`,
  `job.scheduled_time`, `job.next_fire_time`, `job.quartz.volatile` and `job.quartz.stateful`, which are now left out;
* new Probe Group `cache` (Module `db/cache`, key `cache.instrument`, default yes): requests by result (`cache.requests`:
  `hit`, `miss`) and writes by operation (`cache.operations`: `put`, `evict`, `clear`) of every Spring `Cache`
  (`@Cacheable` and direct calls), per cache, with `cache.name` and `cache.result` on the current Span; keys and values
  are never read; new Zabbix template `zorka_cache.yaml`;
* new Probe Groups `hazelcast` (Module `db/hazelcast`, Hazelcast client 5.1.7 to 5.7.0) and `infinispan` (Module
  `db/infinispan`, Hot Rod client 14 to 16), keys `hazelcast.instrument` and `infinispan.instrument`, default yes: one
  `db` Span (an Async Span for single-key async methods) and one `db.client.operation.duration` record per map or cache
  operation; keys and values are never recorded;
* new Module `db/couchbase` with Probe Group `couchbase` (key `couchbase.instrument`, default yes): one `db` Span and one
  call of `db.client.operation.duration` per key-value operation and SQL++ query of the Couchbase Java SDK 3.4 to 3.13,
  with the statement, the server and the Spring Data Couchbase template operation; document ids and contents are never
  recorded, query parameters only with `sql.params = yes`;
* new Module `db/elasticsearch` with Probe Group `elasticsearch` (key `elasticsearch.instrument`, default yes):
  requests of elasticsearch-java 8.5 to 9.5 and of the low-level `elasticsearch-rest-client` and
  `elasticsearch-rest5-client`, sync and async, are one `db` Span and one call of `db.client.operation.duration` each,
  in place of the `http` Span of the Apache client beneath, with endpoint id, index, status, bulk batch size and failed
  items and the Spring Data Elasticsearch template operation; document ids, search bodies and documents are never
  recorded;
* new Probe Group `jpa` (Module `db/jpa`, key `jpa.instrument`, default yes): `jpa.operation` on the JDBC Spans of an
  `EntityManager` operation (`jakarta.persistence` and `javax.persistence`), the statement, flush and entity counts of a
  Hibernate 6 or 7 session (`hibernate.session.*`) on the Span it closes in, `hibernate.flush.duration` per persistence
  unit and `jpa.lock.failures` per kind; Hibernate `Statistics` is not enabled; new Zabbix template `zorka_jpa.yaml`;
* new Module `db/redis` with Probe Group `redis` (key `redis.instrument`, default yes): every command of Lettuce 6.2 to
  7.8 and Jedis 4.3 to 8.0 is one `db` Span (an Async Span under Lettuce) and one call of `db.client.operation.duration`,
  every pipeline of Jedis and of Spring Data Redis one `BATCH` Span; gauges, wait times and timeouts of Jedis pools
  (`db.client.connection.*`, in `zorka_db.yaml`); keys, values and messages of error replies are never recorded;
* Probe Group `redis` also traces the listeners of Spring Data Redis 3.0 to 4.2: one `db` Span per pub/sub message
  (`pubsub.message`) and per stream record (`stream.message`), a Root Span on the listener's thread,
  with the listener in `code.function.name`; channels, stream keys and payloads are never read;
* new Module `db/mongodb` with Probe Group `mongodb` (key `mongodb.instrument`, default yes): every command of the MongoDB
  driver 4.8 to 5.13 (sync and reactive) is one `db` Span and one call of `db.client.operation.duration`, with the Spring
  Data MongoDB template method in `spring.data.operation`; gauges and checkout timeouts of the connection pools
  (`db.client.connection.count`, `.max`, `.timeouts`, template `zorka_db.yaml`); a trace per change-stream event;
  documents and filters are never read;
* new Probe Group `mybatis` (Module `db/mybatis`, key `mybatis.instrument`, default yes): the mapped statement id on the
  JDBC `db` Spans a MyBatis statement runs (`mybatis.statement.id`) and the call metric `mybatis.statement.duration` per
  statement; no plugin is registered; new Zabbix template `zorka_mybatis.yaml`;
* new Probe Group `spring.jdbc` (Module `db/springjdbc`, key `spring.jdbc.instrument`, default yes):
  `spring.jdbc.operation` names the `JdbcTemplate`, `NamedParameterJdbcTemplate` or `JdbcClient` operation on its JDBC
  Spans;
* new Probe Group `spring.tx` (Module `db/springtx`, key `spring.tx.instrument`, default yes): the metric
  `spring.tx.completion.duration` of the commits and rollbacks of Spring's transaction managers, and
  `spring.tx.outcome` and `spring.tx.rollback_cause` on the Span a transaction ends in; new Zabbix template
  `zorka_spring_tx.yaml`;
* new Module `spring/lifecycle` with Probe Group `spring.lifecycle` (key `spring.lifecycle.instrument`, default yes),
  Spring Boot 3.0 to 4.2: the metrics `spring.application.started.time`, `spring.application.ready.time`,
  `spring.application.ready`, `spring.application.availability` (liveness, readiness), and per health indicator
  `spring.health.status` and `spring.health.check.duration`; new Zabbix template `zorka_spring_lifecycle.yaml`;
* new Module `mail` with Probe Group `mail` (key `mail.instrument`, default yes): every outgoing send through Spring's
  `MailSender`/`JavaMailSender` or `Transport` of Jakarta Mail and Java Mail is one `mail` Span with the SMTP server and
  the message count, and one call of `mail.client.operation.duration` per server; addresses, subjects and content are
  never read; new Zabbix template `zorka_mail.yaml`;
* Kafka, Pulsar and AMQP 1.0 `receive`, WebSocket message and MongoDB change-event Spans get a trace context with
  `tracer.distributed = yes`: inside another Span they stay in its Trace (`span.kind` `CLIENT` or `COMPONENT`);
* so do CXF server, JBoss EJB3 and failed `RabbitTemplate` publish Spans (`span.kind` `SERVER`, `COMPONENT`,
  `PRODUCER`);
* new Module `spring/integration` with Probe Group `integration` (key `integration.instrument`, default yes): Spring
  Integration's message handlers, message-driven inbound messages, polls that found a message and calls of gateway
  interfaces are `integration` Spans, reply timeouts of gateways are errors, empty polls are only counted; metrics
  `integration.handler.duration`, `integration.poll.count` and `integration.gateway.timeouts`; new Zabbix template
  `zorka_integration.yaml`;
* new Module `db/r2dbc` with Probe Group `r2dbc` (key `r2dbc.instrument`, default yes): every statement of r2dbc-postgresql
  1.0 and 1.1 and r2dbc-h2 1.0 and 1.1 is one `db` Span in the trace of the `DatabaseClient` caller and one call of
  `db.client.operation.duration`; `zorka.db.async.outcome` tells a cancelled result from a complete one; r2dbc-pool
  connections used, idle, maximum and pending are `db.client.connection.*`;
* `r2dbc` also traces and counts the statements of r2dbc-mysql 1.0.6 to 1.4, r2dbc-mariadb 1.1 to 1.4, r2dbc-mssql 1.0
  and oracle-r2dbc 1.0 to 1.3 (limits on the `r2dbc` page);
* new `Tracer.asyncBeginIn`: begins an Async Span whose parent is the context bound to a hand-off key;
* new Probe Group `resilience` (Module `spring/resilience`, key `resilience.instrument`, default yes): every operation
  retried by spring-retry 2.0.4 to 2.0.13 or by the retry of Spring Framework 7 is counted (`retry.calls`,
  `retry.attempts`) and described by `retry.system`, `retry.name`, `retry.attempts` and `retry.outcome` on the current
  Span; new Zabbix template `zorka_resilience.yaml`;
* new Module `db/springdata` with Probe Group `spring.data` (key `spring.data.instrument`, default yes): every
  synchronous Spring Data repository call of any store is one `db` Span around the Spans of its statements or commands,
  with the repository, the method, the kind of its query and its number of JDBC statements, and one call of
  `spring.data.repository.invocation.duration`; Data JDBC aggregate operations
  (`spring.data.aggregate.operation.duration`) and the repository of a Data REST request on its server Span; new Zabbix
  template `zorka_spring_data.yaml`;
* `spring.data`: calls of reactive repository methods are counted per repository and method
  (`spring.data.repository.reactive.invocations`, Zabbix family `spring.data.repository.reactive`), without a Span;
* a Span no longer holds more records than `tracer.max.trace.records` after traced calls nested outside any trace (it
  held up to the depth of the nesting more), nor fewer after a dropped Span;
* new Module `libs/resilience4j` in Probe Group `resilience` (Resilience4j 2.0.2 to 2.4.0): every synchronous call through a
  `CircuitBreaker` is one `breaker` Span with the state and the outcome; calls (`breaker.calls`), state changes
  (`breaker.transitions`) and the state itself (`breaker.state`) are metrics; operations of its `Retry` are recorded as
  those of spring-retry are;
* Hystrix (`libs/hystrix`) belongs to Probe Group `resilience` and obeys `resilience.instrument`; its `breaker` Spans get
  `breaker.state` and `breaker.outcome`, and its commands are counted in `breaker.calls`;
* Extension API 1.2: `Dyn.view`, `Dyn.fieldView` and `Dyn.pathView` make handles for `Dyn.as`, `Dyn.field` and `Dyn.get` on
  hot paths; `Tracer.attrId` and `Tracer.newAttrById` save the lookup of an attribute name on every call;
  `Spy.onAnnotations` passes the annotations of one package, with their values, and the parameter names of each method
  to a handler that returns spy definitions for it; `Spy.instance` creates a definition without probes;
  `Tracer.traceBeginIfNone` begins a Span unless the method has one; `Tracer.traceErrorExpected` keeps an expected
  exception from marking the method's Span as an error, in the agent and in zico (`TRACE_END` flag 0x4000; an older
  zico still shows such a Span as failed);
* zico no longer shows a nested Span too short to be sent on its own, and the calls inside it, as failed when nothing
  failed, nor a call that returned before its method began a Span; this needs the 3.0 agent, data of older agents is
  shown as before;
* zico no longer stores a nested Span too short to be sent on its own once more for each sent Span around it;
* a nested Span whose own trace record the agent lost (the queue of `tracer.net.http.qlen` records was full, or zico could
  not be reached or refused it up to the last retry) is stored by zico from the record of a Span around it that gets
  through, together with the short Spans inside it; it showed only in the Call Tree there, and still does when a try
  ended without a clear answer (e.g. a read timeout), as zico may have stored the Span already;
* the agent logs a session unknown to zico (HTTP 401, e.g. after a restart of zico) as one info line, no longer as an
  error with a stack trace; a second 401 for the same record, or any 401 with `tracer.net.http.retries = 0`, is still an
  error;
* the Call Tree shows an exception that passed through several calls as an error of the call that threw it (and of the calls
  that begin a Span it left), no longer of every other call on its way, and the number of errors of a Span no longer counts
  those other calls; a Span an exception left shows that exception, not one it caught before; this needs the 3.0 agent;
* limiters in Probe Group `resilience`, metrics only: `@ConcurrencyLimit` of Spring Framework 7.0.4 and later
  (`concurrency_limit.in_progress`, `.wait.duration`, `.calls`), and the semaphore `Bulkhead` and the `RateLimiter` of
  Resilience4j (`bulkhead.available_permits` and `.calls`, `ratelimiter.available_permits` and `.calls`);
* new Module `annotations` (Probe Group `annotations`, created by `init`): Spans, attributes and metrics for the methods that
  an application marks with the annotations of the new library `zorka-annotations` (`@Trace`, `@TracePoint`, `@Attr`, `@Timed`,
  `@Counter`, `@Gauge`, `@Failure`); new keys `annotations.instrument`, `annotations.exclude`,
  `annotations.label.values.max` and `annotations.text.max`; mistakes in annotations are reported once in the agent log;
* application requests on virtual threads no longer hang in the agent's hand-over of a finished trace on JDK 25 to
  25.0.2 (JDK-8369227: a virtual thread can miss its wake-up after a timed park): the queues between application
  threads and agent threads take no lock on the application's side, and a virtual thread that finds the queue full
  drops the record at once instead of waiting up to 1 ms (platform threads still wait); the queue
  of `SpyLib.asyncCollector` takes no lock either;
* an output of the agent (traces, metrics, log) goes on after an `Error` thrown for one record, or elsewhere in its
  cycle (its thread ended, and it sent nothing more until the JVM's restart); the record is lost, and an output of
  traces to zico starts a new session with zico;
* fixed: with every log output off the agent kept all its log messages in memory until the JVM ended; it drops them now;
* fixed: with several log outputs on, the messages logged before the start were usually lost: each output gets them now;
* fixed: a syslog address that cannot be used (`zorka.log.syslog.addr`) could leave the agent without any log output, the
  error included; it is reported now, and without another output the messages go to the console;
* fixed: Modules listed in `modules` lost their Probes on classes loaded before the agent (JDK classes, classes of an
  earlier `-javaagent`), as the agent registered its class transformer only after it had started the Modules;

Zorka 2.0.2 (2023-12-18)
------------------------

* JDK17 compatibility updates;
* update asm library;

Zorka 2.0.1 (2020-08-10)
-------------------------

* fix: error messages in UtilProcessorFn;


Zorka 2.0.0 (2020-04-03)
-------------------------

* fix: Prometheus scrapping mode;
* fix: zipkin/jaeger output;
* fix: TLS support for internal HTTP server;


Zorka 1.90.9 (2020-03-07)
-------------------------

* search functionality in memory chunk store;
* simplify collector: keep symbols along with trace chunk data;
* various fixes;


Zorka 1.90.8 (2020-02-20)
-------------------------

* collector: trace data compression;
* new functions for password encryption;
* fix: built-in tracer exclusions not loading properly;


Zorka 1.90.7 (2020-02-11)
-------------------------

* update: ASM 7.2 (code compiled by JDK13 compiler now works);
* thread monitoring: ranking with cpu utilization;
* thread monitoring: thread contention log;
* generic servlet container instrumentation;
* remove snmp trapper support;
* remove nagios support;
* remove normalizers framework;
* tracing context propagation compatible with Zipkin/Jaeger/W3;
* zipkin trace output (v2, http/json);
* simplify agent-collector interaction & collector side data model;


Zorka 1.90.6 (2019-01-19)
-------------------------

* fix bugs causing some classes to be skipped by instrumentation engine;
* SLA calculation code removed from ZorkaStats;
* new NIO based network server (based on http-kit);
* Prometheus scrapping mode - rudimentary implementation;
* fix: request parsing for Zabbix 4.0;
* zico2: switched to binary agent-collector protcol (no base64 anymore);
* zico2: optional TLS encryption between agent and server;
* new HTTP client code with TLS support and keep-alive;
 

Zorka 1.90.5 (2018-11-05)
-------------------------

* agent registration from command line;
* hystrix instrumentation & dtrace support;
* spring AMQP instrumentation & dtrace support;
* internal: intra-thread communication via SpyStateShelf;
* internal: preliminary TLS support, http service implementation;
* fix: NPEs in SpyClassResolver causing some classes being not instrumented;
* fix: jvm http client now working properly;


Zorka 1.90.4 (2018-09-24)
-------------------------

* new high performance tracer implementation (experimental, not yet fully stable);
* automated tracer tuning;
* flex messaging library support; 
* fixes: agent config reload;
* reinstrument classes in background;
* distributed tracing: quarts;


Zorka 1.90.3 (2018-08-16)
-------------------------

* distributed tracing support (see docs);
* `spring.version` option - switch between spring3 and spring5;
* cleanups, cut useless dependencies and components (zorka-viewer, fest);


Zorka 1.90.2 (2018-06-14)
-------------------------

* Fix: try/catch on constructors generated verify errors on JDK8+;
* Fix: return probes for long and double types caused verify errors;
* Fix: generate proper stack frames for constructors;
* JDK9, JDK10, JDK11, GraalVM now works properly (tested only on Tomcat);
* pre- and post- instrumentation bytecode dump functionality (useful for debugging);
* new tracer function: force trace record to be always submitted; 


Zorka 1.90.1 (2018-05-04)
-------------------------

* this is development version: things may change in unpredictable ways;
* released along with next gen ZICO collector (development snapshot);


Zorka 1.1.1 (2018-02-24)
-------------------------

* this is development version: things may change in unpredictable ways;
* automatic detection of application servers and frameworks;
* environment variables, system properties, references in zorka.properties;
* description field in zorka metrics (useful for autodiscovered items);
* InfluxDB integration (HTTP push via perfmon library);
* use slf4j instead of custom logging API (jarjar moves all classes aside, so no conflicts should occur);
* OpenTSDB integration (HTTP push via perfmon library);
* Graphite integration (TCP/pickle push via perfmon library);
* Prometheus integration (via Push Gateway); 
* include BSH and libsnmp into agent codebase;
* HTTP/CBOR tracer output - fixes and protocol changes;


Zorka 1.0.16 (2017-11-22)
-------------------------

* update: ASM 6.0;
* Wildfly 8.x/9.x: catch HTTP traces in the lowest layer of Undertow;
* Wildfly 10.x, 11.x support;
* Alfresco 2017+ support;
* HTTP/CBOR tracer output (new CBOR collector is yet to be released);
* fixes & performance improvements for active checks (by dd00ff@github);
* add Zabbix host metadata to default and sample property files;
* detect and skip instrumentation if argument index out of scope;
* templates for Zabbix 3.x + support for automatic registration;
* new tracer.min.trace.calls setting to ease tracer tuning;
* Various fixes;

This version is released after a long break. As full QA/testing process hasn't
been fully restarted, please test agent in a non-production environment first. 


Zorka 1.0.15 (2015-11-29)
-------------------------

* Minor fixes for ZICO UI;
* Unboundid LDAP SDK support;
* Fix/extend nagios scipts;
* Preliminary support for Clojure+Ring/Jetty;


Zorka 1.0.14 (2015-08-29)
-------------------------

* Apache HTTPClient support
* various fixes


Zorka 1.0.13 (2015-05-20)
-------------------------

* LDAP login for ZICO collector


Zorka 1.0.12 (2015-03-01)
-------------------------

* get rid of gson dependency;
* various fixes;


Zorka 1.0.11 (2015-02-01)
-------------------------

* automatically determine stack frame computation (JDK7+);
* agent: fixes (MySQL, thread pools);
* collector: fixes (NPE when resetting password);


Zorka 1.0.10 (2015-01-01)
-------------------------

* zorka: performance SLA calculation for ZorkaStats;
* zico: reduce memory consumption;
* several bufixes;


Zorka 1.0.9 (2014-10-13)
------------------------

* fix: proper ASM5 instruction set version in ASM class reader;
* ZICO: pivot (aggregate) view of collected traces;
* zico-util: improve parallelism of index rebuild op (by sorting host dirs by size);

Zorka 1.0.8 (2014-09-29)
------------------------

* active checks: fixes, new templates;
* ZICO UI: many fixes, regexp search;


Zorka 1.0.7 (2014-09-05)
------------------------

* more fixes to ZICO collector;
* HTTP/SQL/EJB tagging and classification;
* active checks for Zabbix (makotoiguchi);


Zorka 1.0.6 (2014-07-27)
------------------------

* bugfix release


Zorka 1.0.5 (2014-07-22)
------------------------

* CAS integration;
* fixes and refactorings;


Zorka 1.0.4 (2014-05-27)
------------------------

* lots of UI bugs fixed after scrapping GXT;
* use REST+JSON for communication between UI and collector (get rid of RequestFactory);
* ZICO collector now requires Java 8 to work;


Zorka 1.0.3 (2014-05-19)
------------------------

* enhance nagios commands framework, predefined commands for JVM, HTTP, SQL etc.
* update dependencies: asm, fressian;
* revamp ZICO UI (get rid of GXT, upgrade to GWT 2.6, Jetty 9);


Zorka 1.0.2 (2014-05-03)
------------------------

* hide BSH scripts inside agent jar (yet scripts/ directory for user scripts still works)
* JMX values scanner for Nagios - with aggregates and other features;


Zorka 1.0.1 (2014-03-31)
------------------------

* grouping hosts in ZICO collector;
* bugfixes;


Zorka 1.0.0 (2014-03-01)
-------------------------

* support for JDK 8 (generating stack maps for instrumented code);
* Tomcat 8 now officially supported;
* UI: filter traces by timestamp, other EQL fixes;
* UI: fixes for safe mode and host properties editing;


Zorka 0.9.19 (2014-02-22)
-------------------------

 * Glassfish 4.0 support;
 * agent: util.tapInputStream(), util.tapOutputStream() for wiretaping streams;
 * SOAP monitoring: support for Apache CXF framework;
 * REST monitoring: general config + support for Apache CXF framework;


Zorka 0.9.18 (2014-02-15)
-------------------------

 * SOAP monitoring (with Axis 1.x support, more to come);
 * Wildfly 8.0 + Undertow support;
 * JBoss Management (DMR) access via zorka agent;


Zorka 0.9.17 (2014-02-08)
-------------------------

 * support for Spring MVC tracing/monitoring;
 * support for Quartz tracing/monitoring
 * fix: data corruption in ZICO collector;


Zorka 0.9.16 (2014-02-01)
-------------------------

 * fixes for agent operating in Windows env (paths, log buffering etc.);
 * various collector / UI fixes;
 * JMS monitoring support;
 * file/zabbix/syslog trappers for EJB/HTTP/SQL/JMS slow/error query logs;
 * rudimentary application auditing framework (only JBoss7 supported at the moment);


Zorka 0.9.15 (2014-01-15)
-------------------------

 * lot of fixes, collector and collector UI;


Zorka 0.9.14 (2014-01-02)
-------------------------

 * collector: rewrite trace indexing and search engine; use MapDB+RDS instead of SQL;
 * lots of fixes;


Zorka 0.9.13 (2013-12-16)
-------------------------

 * agent: online reconfiguration (via `zorka.reload[]` or built in MBean);
 * agent: jetty 6.x support script;
 * collector: user database with access control to particular hosts for ordinary users;
 * collector: faster method call tree;
 * lots of small fixes as usual;


Zorka 0.9.12 (2013-11-20)
-------------------------

 * agent: websphere support (HTTP, EJB3 tracing, PMI access, rudimentary PMI templates for zabbix);
 * agent: MuleESB support (tracing flows, dispatchers,flow components, maintaining ZorkaStats, zabbix templates etc.);
 * agent: LDAP monitoring (tracing LDAP searches, maintaining ZorkaStats);
 * agent: improve HTTP tracing (headers, cookies, redirections);
 * agent: revive and extend zabbix templates for JBoss, Tomcat etc.
 * agent: improve ZICO performance with bulk ZICO transfers;
 * agent: prioritized class/method matchers;
 * agent: `zorka.require()` function to include scripts from other scripts;
 * agent: get rid of profiles, rework scripts to be included directly from `zorka.properties`;
 * agent: tracer tuning embedded directly in agent scripts (no need for manual tuning for every new application);
 * agent: instrumentation engine statistics: time spent on matching, instrumentation etc. (available as ZorkaStats);
 * agent: throughput monitoring implemented in ZorkaStats;
 * collector: asynchronous DB writer for TRACES table to eliminate lags caused by MySQL hiccups;
 * collector: admin and viewer roles for collector;
 * collector: option to disable/enable collection from particular hosts available from UI;
 * collector: case-insensitive search in trace detail panel (full-text only for now);
 * lots of small fixes;


Zorka 0.9.11 (2013-10-21)
-------------------------

 * agent: checksum calculating spy processors;
 * agent: trace attribute propagation functions;
 * collector: new query language for searching methods inside trace;
 * collector: lots of UI fixes and polishes;
 * collector: enhance self-monitoring (trace and monitor submission chain);


Zorka 0.9.10 (2013-09-30)
-------------------------

 * rename zorka-central -> zico;
 * match classes and methods by interface (with recursion);


Zorka 0.9.9 (2013-09-15)
------------------------

 * many improvements and fixes in zorka-central;
 * unified scripts and  for JDBC monitoring;


Zorka 0.9.8 (2013-09-01)
------------------------

 * zorka-central - (rudimentary) network trace collector;
 * agent profiles - multiple script configuration in single directory;
 * usual fixes;


Zorka 0.9.7 (2013-07-07)
------------------------

 * use fressian format for saving traces;
 * congestion monitoring (via ZorkaStats);
 * lots of fixes;


Zorka 0.9.6 (2013-05-01)
------------------------

 * better security with zorka.allow() function;
 * load additional property files with zorka.loadCfg() function;
 * programmatic tracer attribute setting with tracer.newAttr() function;
 * lots ot fixes


Zorka 0.9.5 (2013-04-15)
------------------------

 * hiccup meter (based on Azul's hiccup metering utility);
 * tracer support for WSO2;
 * JBoss7 domain mode support (zorka home dir now can be passed as system property);
 * microsecond and nanosecond resolution for MethodCallStats;
 * proper query execution timeout handling in BSH agent;


Zorka 0.9.4 (2013-04-02)
------------------------

 * unify argument ordering of Spy;
 * sample JDBC script for PostgreSQL (long queries, trace attrs, stats);
 * refactor zorka-common+zorka-agent -> zorka-core+zorka-agent;
 * bugfixes;


Zorka 0.9.3 (2013-03-23)
------------------------

 * support for JDK5;
 * fixes;


Zorka 0.9.2 (2013-03-11)
------------------------

 * enhance trace viewer, get rid of unnecessary dependencies;
 * new 'local max' attribute maintained by method call statistics;


Zorka 0.9.1 (2013-02-28)
------------------------

 * zorka diagnostics (with zabbix template) - mbean for monitoring agent health
 * lots of fixes for viewer and agent itself;


Zorka 0.9 (2013-02-05)
----------------------

 * tracer enhancements and bugfixes;
 * performance metrics collector that adds collected data to tracer files;
 * new JMX query / object graph traversal DSL;
 * `zabbix.discovery()` now uses JMX query DSL;
 * convenient API for accessing `zorka.properties` settings from BSH scripts;


Zorka 0.8 (2013-01-20)
---------------------

 * rudimentary method call tracer implemented;
 * zorka-viewer: trace files viewer;


Zorka 0.7 (2013-01-06)
----------------------

 * refactor spy API to use string keys (instead of convoluted stage-slot convention);
 * get rid od ON_COLLECT stage, use asynchronous queue collector;
 * refactor logger to act as aggregator of (attachable) trappers, remove loggger <-> file trapper redundancies;
 * lots of redundant code eliminated (eg. threading code in trappers, rank listers, agent integrations etc.)
 * lots of cleanups, javadocs, bugfixes, simplify package structure and limit inter-package dependencies;
 * performance optimization of ZorkaStatsCollector (and removal of JmxAttrCollector);
 * rudimentary stress testing / microbenchmarking framework implemented;
 * spy now supports OSGi-based frameworks (eg. WSO2 Carbon, see sample script on how to configure it);
 * remove custom pool executors, use standard ThreadPoolExecutor instead;
 * support for matching classes and methods by annotations;


Zorka 0.6 (2012-12-22)
----------------------

 * normalization of xQL queries (all major query languages);
 * normalization of LDAP search queries;
 * file trapper (logs events to files instead of syslog/zabbix/SNMP);
 * composite processing chains and comparator filters;
 * zorka API overhaul (yet more refactoring are on the way);


Zorka 0.5 (2012-12-07)
----------------------

 * syslog trapper support;
 * snmp trapper support (traps and value get interface);
 * zabbix trapper;
 * config scripts and zabbix templates for JBoss 7;
 * documentation: converted to `md` format; more interesting examples (eg. CAS auditing);


Zorka 0.4 (2012-11-26)
----------------------

 * documentation updates, cleanups and fixes (as usual);
 * nagios NRPE protocol support;
 * thread rank ported to new ranking framework;
 * new - circular buffer aggregate;


Zorka 0.3 (2012-11-10)
----------------------

 * basic ranking framework (working with Zorka MethodCallStats);
 * implement missing collectors of ZorkaSpy;
 * implement missing processors in ZorkaSpy;
 * support for IBM JDK and JRockit;
 * documentation updates, cleanups and fixes;


Zorka 0.2 (2012-11-04)
---------

 * new ZorkaSpy instrumentation engine (incomplete, yet functional);
 * get rid of lib/*.jar files, embed them into agent.jar;
 * get rid of j2ee dependencies (use reflection instead);
 * remove zorka5.sar module and jboss dependencies (use instrumentation instead);
 * documentation updates, many little cleanups and fixes;


Zorka 0.1 (2012-09-19)
----------------------

 * initial release;
 * zabbix integration;
 * basic functions for accessing JMX data;
 * rudimentary instrumentation engine (ZorkaSpy);


