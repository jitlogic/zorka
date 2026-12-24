---
layout: docs
title: "Built-in Modules"
short: "Modules"
comment: "what the agent can monitor"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 15
---

Everything the agent monitors is done by Modules. A Module instruments one kind of application, server or library
(or provides one agent function, for example the Zabbix listener) and brings its own configuration options and
Zabbix Keys. This page lists the Modules built into the agent. See [Getting Started](start.md) for the ways of
creating them.

A Module is created in one of three ways:

* by a Module Trigger: a class name prefix; when the agent sees a class with such a prefix loading (or already loaded,
after a reload) it creates the Module; Triggers can be switched off with `modules.auto = no`;

* by listing its id in `modules`;

* by another Module: a Module creates the Modules it needs, for example `jdbc` creates `tracer`; this is automatic
and needs no configuration.

Modules marked "no Module Trigger" are created only by one of the last two ways. Additional rules can be added or
changed with `auto.<prefix> = <module id>`.

### Probe Groups

A Module that instruments more than one thing can put its Probes into Probe Groups. A group has a name, such as
`http.server`, and one switch for all its Probes:

* `<group>.instrument = yes|no` switches a group on or off. When it is not set a group is on, except an Optional
  Probe Group, which is off by default;

* `instrument.optional = no` is the default of every Optional Probe Group that has no key of its own; set it to `yes`
  to switch all of them on;

* Modules that share a group share its key: `http.server.instrument = no` switches the group off in every Module
  that joined it.

The groups of each Module, with their keys and defaults, are on the pages of the Modules.

### Agent

* `init` - base setup, the only Module listed in `modules` by default; creates `zabbix` (unless `zabbix = no` and
`zabbix.active = no`), `tracer` (when `tracer = yes`), `metrics` (when any metrics output is enabled), `annotations`
(unless `annotations.instrument = no`) and `jvm`; no Module Trigger;

* `jvm` - JVM monitoring: memory, threads, garbage collection, CPU hiccup meter, thread dumper; no Module Trigger,
created by `init`; options: [JVM](jvm.md);

* `zabbix` - Zabbix agent (passive listener and active agent) with the `agent.*` Zabbix Keys; no Module
Trigger, created by `init`; options: [Zabbix](../monitor/zabbix.md);

* `tracer` - application tracing: matchers, outputs, ZICO and Zipkin; no Module Trigger, created by `init` when
`tracer = yes` and by the Modules that instrument applications; options: [Tracer](tracer.md);

* `metrics` - pushing JVM and agent statistics to InfluxDB, OpenTSDB, Graphite or Prometheus; no Module Trigger,
created by `init`; options: [Metrics](../monitor/metrics.md);

* `annotations` - Spans, attributes and metrics for the methods that an application marks with the annotations of the library
`zorka-annotations` (Probe Group `annotations`); no Module Trigger, created by `init`; creates `tracer`; options:
[annotations](../probes/annotations.md);

### Web and servlet containers

* `http` - shared HTTP and servlet monitoring: statistics, tracing, request parameters, cookies and headers;
Module Triggers: `javax.servlet`, `jakarta.servlet`; options: [http.server](../probes/http.server.md),
[http.client](../probes/http.client.md);

* `http/jdk-client` - the JDK's `HttpURLConnection` and `java.net.http.HttpClient` as HTTP clients; creates `http`;
Module Triggers: `sun.net.www.protocol.http.HttpURLConnection`, `jdk.internal.net.http.HttpClientImpl`,
`sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection`; options:
[http.client](../probes/http.client.md);

* `http/jetty-client` - the Jetty HTTP client 11, 12.0 and 12.1 (`Request.send`, both API namespaces) and its
connection pools; creates `http`; Module Trigger: `org.eclipse.jetty.client.`; options:
[http.client](../probes/http.client.md);

* `http/okhttp` - OkHttp 4.x and 5.x calls (`Call.execute`, `enqueue`) and connection pools; creates `http`; Module
Trigger: `okhttp3.`; options: [http.client](../probes/http.client.md);

* `http/spring-client` - Spring's `RestTemplate` and `RestClient` requests (`ClientHttpRequest`); creates `http`;
Module Trigger: `org.springframework.http.client.`; options: [http.client](../probes/http.client.md);

* `libs/webclient` - Spring WebFlux's `WebClient` exchanges, Reactor Netty's `HttpClient` requests (used directly or
under `RestClient`) and Reactor Netty connection pools; creates `http`; Module Triggers:
`org.springframework.web.reactive.function.client`, `reactor.netty.http.client`, `reactor.netty.resources`; options:
[http.client](../probes/http.client.md);

* `http/spring-mvc` - Spring MVC route, handler method, resolved exception and view render on the `http` server Span
(Probe Group `http.server`); Module Trigger: `org.springframework.web.servlet`; options: [http.server](../probes/http.server.md);

* `http/spring-codec` - time, size and media type of the bodies that Spring MVC message converters and WebFlux and
`WebClient` codecs read and write, on the `http` Span (Probe Group `http.codec`); creates `http`; Module Triggers:
`org.springframework.web.servlet.mvc.method.annotation`, `org.springframework.http.codec`,
`org.springframework.core.codec`; options: [http.codec](../probes/http.codec.md);

* `apache/catalina` - Tomcat / Catalina request tracing and statistics; Module Triggers: `org.apache.catalina`,
`org.apache.coyote`; options: [Tomcat](../appsrv/tomcat.md);

* `apache/tomcat` - Tomcat thread pool and connection gauges of embedded Tomcat (Probe Group `http.server`, no MBean
registry needed), creates `apache/catalina`; Module Trigger: `org.apache.tomcat`; options: [Tomcat](../appsrv/tomcat.md);

* `servers/jetty` - Jetty request tracing and statistics; Module Trigger: `org.eclipse.jetty`; options:
[Jetty](../appsrv/jetty.md);

* `servers/undertow` - Undertow (Wildfly) request tracing and statistics; Module Trigger: `io.undertow`; options:
[Wildfly](../appsrv/wildfly.md);

* `servers/grizzly` - Grizzly request tracing and statistics; Module Trigger: `org.glassfish.grizzly`; created also
by `servers/glassfish`; no options page;

* `servers/glassfish` - Oracle GlassFish: EJB tracing and statistics, creates `jvm`, `ejb`, `jms`, `servers/grizzly`
and `libs/jersey`; Module Trigger: `com.sun.enterprise`; options: [Glassfish](../appsrv/glassfish.md);

* `servers/wls` - Oracle WebLogic: HTTP and EJB tracing and statistics, creates `jvm`, `http`, `ejb`, `jms` and
`apache/cxf`; Module Triggers: `com.bea`, `weblogic`; options: [WebLogic](../appsrv/wls.md);

* `servers/jbossejb` - JBoss / Wildfly EJB tracing and statistics, creates `ejb`; no Module Trigger: list it in
`modules` (together with `ejb` and `jms`) as described in [Wildfly](../appsrv/wildfly.md);

### Web services, EJB and messaging

* `mail` - outgoing mail through Spring's `MailSender`/`JavaMailSender` or `Transport` of Jakarta Mail and Java Mail: one
`mail` Span per send and the metric `mail.client.operation.duration` per SMTP server (Probe Group `mail`); Module
Triggers: `jakarta.mail`, `javax.mail`, `org.springframework.mail`; options: [mail](../probes/mail.md);

* `ejb` - shared EJB monitoring: statistics and tracing; no Module Trigger, created by the EJB container Modules
(`servers/*`) or listed in `modules`; options: [EJB](../probes/ejb.md);

* `jms` - JMS monitoring (Probe Group `jms`): sends, listeners (Spring's listener containers included) and receives of
`javax.jms` and `jakarta.jms` clients; Module Triggers: `javax.jms`, `jakarta.jms`; options: [JMS](../probes/jms.md);

* `rest` - shared REST settings (`rest.*` keys), no instrumentation of its own; no Module Trigger, created by the Modules
of REST frameworks; options: [REST](../probes/jaxrs.md);

* `soap` - shared SOAP settings (`soap.*` keys), no instrumentation of its own; no Module Trigger, created by the
Modules of SOAP frameworks; options: [SOAP](../probes/soap.md);

* `apache/axis2` - Apache Axis 2 server tracing, creates `soap`; Module Trigger: `org.apache.axis2`;
options: [SOAP](../probes/soap.md);

* `apache/cxf` - Apache CXF tracing (SOAP and REST, server and client), creates `soap` and `rest`; Module Trigger:
`org.apache.cxf`; options: [CXF](../libs/cxf.md);

* `libs/springws` - Spring WS 4.0 to 5.1 endpoints (SOAP operation on the `http` server Span) and `WebServiceTemplate`
client Spans, creates `soap` and `http`; Module Trigger: `org.springframework.ws`; options: [SOAP](../probes/soap.md);

* `libs/jersey` - Jersey 3.1 and 4.0 resource method and route on the `http` server Span, creates `rest` and `http`; Module Trigger:
`org.glassfish.jersey`;
options: [REST](../probes/jaxrs.md);

* `messaging/kafka` - Kafka clients (kafka-clients 3.3.2 to 4.4.0): producer publish Spans to the broker ack with
trace context in the record headers, consumer poll and commit metrics (Probe Group `kafka`); Module Triggers:
`org.apache.kafka`, `org.springframework.kafka`, `reactor.kafka`; options: [Kafka](../probes/kafka.md);

* `messaging/pulsar` - Apache Pulsar clients and Spring Pulsar (pulsar-client 3.1.3 to 4.2.5 and 5.0.1, Spring
Pulsar 1.0.12 to 2.0.8): `send` Spans from the send to the client's completion with trace context in the message
properties, listener `process` traces continuing the sender's trace, `receive` Spans, nack and redelivery counts
(Probe Group `pulsar`); Module Triggers: `org.apache.pulsar`, `org.springframework.pulsar`,
`org.apache.pulsar.spring`; options: [Pulsar](../probes/pulsar.md);

* `messaging/rabbit` - RabbitMQ over AMQP 0-9-1 (spring-rabbit 3.0 to 4.2, amqp-client 5.16 to 5.37) and AMQP 1.0
(RabbitMQ AMQP 1.0 client 0.8.0 and 1.7.0, spring-rabbitmq-client 4.0 to 4.2) and RabbitMQ Streams (stream-client
0.8.0 to 1.12.0, spring-rabbit-stream 3.0 to 4.2): publish Spans of `RabbitTemplate`, `basicPublish`, AMQP 1.0
`Publisher`s (from the publish to the broker's outcome), `RabbitStreamTemplate` and stream `Producer`s (with a
confirmation Async Span), consumer roots of Spring listener containers, application `Consumer`s, AMQP 1.0
`MessageHandler`s and stream consumers (Probe Group `rabbit`); Module Triggers: `com.rabbitmq`,
`org.springframework.amqp.rabbit`, `org.springframework.amqp.rabbitmq`, `org.springframework.rabbit.stream`;
options: [RabbitMQ](../probes/rabbit.md);

* `apache/activemq` - Apache ActiveMQ: `activemq.health` Zabbix Key, creates `servers/jetty`; Module Trigger:
`org.apache.activemq`; options: [JMS](../probes/jms.md);

* `apache/camel` - Apache Camel routes and endpoint sends: a trace per exchange, redeliveries, route durations (Probe
Group `camel`); Module Trigger: `org.apache.camel`; options: [Camel](../probes/camel.md);

* `apache/httpclient` - Apache HTTP clients (commons-httpclient 3.x, HttpClient 4.5, HttpAsyncClient 4.1 and
HttpClient 5.1 to 5.6, classic and async) request tracing and connection pool gauges; creates `http`;
Module Triggers: `org.apache.commons.httpclient`, `org.apache.http`, `org.apache.hc.client5.`; options: [http.client](../probes/http.client.md);

### Databases

* `jdbc` - SQL calls through any JDBC driver and connection pool; Module Triggers: `java.sql.`, `javax.sql.` and the
class name prefixes of the common drivers and pools; replaces `sql`, `jdbc/db2`, `jdbc/h2`, `jdbc/jtds`, `jdbc/mssql`,
`jdbc/mysql`, `jdbc/oracle`, `jdbc/pgsql` and `jdbc/wasjdbc`, which are aliases of it now (one warning each); options:
[SQL](../probes/jdbc.md);

* `db/cache` - hits, misses and writes of Spring caches, per cache (Probe Group `cache`); Module Trigger:
`org.springframework.cache.`; options: [Cache](../probes/cache.md);

* `db/cassandra` - Cassandra: CQL requests of the java-driver as `db` Spans and `db.client.*` metrics, with the Spring Data
Cassandra template method they were made in (Probe Group `cassandra`); Module Triggers: `com.datastax.oss.driver`,
`org.springframework.data.cassandra`; options: [cassandra](../probes/cassandra.md);

* `db/couchbase` - Couchbase Java SDK 3.4 to 3.13 and Spring Data Couchbase 5.0 to 6.2: a `db` Span per key-value
operation and SQL++ query, from the send to its completion (Probe Group `couchbase`); Module Triggers:
`com.couchbase.client`, `org.springframework.data.couchbase`; options: [Couchbase](../probes/couchbase.md);

* `db/elasticsearch` - Elasticsearch requests of elasticsearch-java 8.5 to 9.5, of the low-level
`elasticsearch-rest-client` and `elasticsearch-rest5-client` and the operations of Spring Data Elasticsearch: one `db`
Span per request in place of the `http` Span, bulk batch size and failed items (Probe Group `elasticsearch`); creates
`http`; Module Triggers: `co.elastic.clients`, `org.elasticsearch.client`, `org.springframework.data.elasticsearch`;
options: [Elasticsearch](../probes/elasticsearch.md);

* `db/hazelcast` - a `db` Span and the metric `db.client.operation.duration` per map operation of a Hazelcast client
(Probe Group `hazelcast`); Module Trigger: `com.hazelcast.client`; options: [Hazelcast](../probes/hazelcast.md);

* `db/infinispan` - the same per `RemoteCache` operation of the Infinispan Hot Rod client (Probe Group `infinispan`);
Module Trigger: `org.infinispan.client.hotrod`; options: [Infinispan](../probes/infinispan.md);

* `db/jpa` - JPA and Hibernate: the `EntityManager` operation on JDBC Spans, per-session statement, flush and entity
counts, flush timing and lock failures (Probe Group `jpa`), creates `jdbc`; Module Triggers: `jakarta.persistence`,
`javax.persistence`, `org.hibernate`; options: [jpa](../probes/jpa.md);

* `db/mongodb` - MongoDB: commands of the sync and the reactive driver as `db` Spans and `db.client.*` metrics, with the
Spring Data MongoDB template method they were sent in, gauges of the driver's connection pools, a trace per change-stream
event (Probe Group `mongodb`); Module Triggers: `com.mongodb`, `org.springframework.data.mongodb`; options:
[mongodb](../probes/mongodb.md);

* `db/mybatis` - the MyBatis mapped statement id on the JDBC `db` Spans and the call metric `mybatis.statement.duration`
per statement (Probe Group `mybatis`); creates `jdbc`; Module Trigger: `org.apache.ibatis`; options:
[MyBatis](../probes/mybatis.md);

* `db/neo4j` - Neo4j: Cypher queries of the Java driver as `db` Spans and `db.client.*` metrics, with the Spring Data
Neo4j template method they were made in (Probe Group `neo4j`); Module Triggers: `org.neo4j.driver`,
`org.springframework.data.neo4j`; options: [neo4j](../probes/neo4j.md);

* `db/r2dbc` - R2DBC: statements of the PostgreSQL, H2, MySQL, MariaDB, SQL Server and Oracle drivers as `db` Spans in
the caller's trace and `db.client.*` metrics, also through Spring's `DatabaseClient` and Spring Data R2DBC, and gauges
of r2dbc-pool (Probe Group `r2dbc`); Module Triggers: `io.r2dbc`, `io.asyncer.r2dbc`, `org.mariadb.r2dbc`,
`oracle.r2dbc`, `org.springframework.r2dbc`;
options: [r2dbc](../probes/r2dbc.md);

* `db/redis` - Redis: commands of Lettuce and Jedis and pipelines of Spring Data Redis as `db` Spans and `db.client.*`
metrics, a `db` Span per message of Spring Data Redis pub/sub and stream listeners, with gauges of Jedis pools (Probe
Group `redis`); Module Triggers: `io.lettuce.core`, `redis.clients.jedis`, `org.springframework.data.redis`; options: [redis](../probes/redis.md);

* `db/springdata` - Spring Data: a `db` Span and a duration per synchronous repository call of any store, a count of
reactive repository calls, Data JDBC aggregate operations, the repository of a Data REST request (Probe Group
`spring.data`), creates `jdbc` and `http`;
Module Triggers: `org.springframework.data.repository`, `org.springframework.data.jdbc.core`,
`org.springframework.data.rest.webmvc`; options: [spring.data](../probes/spring.data.md);

* `db/springjdbc` - Spring JDBC: the `JdbcTemplate`, `NamedParameterJdbcTemplate` or `JdbcClient` operation on JDBC
Spans (Probe Group `spring.jdbc`), creates `jdbc`; Module Trigger: `org.springframework.jdbc`; options:
[spring.jdbc](../probes/spring.jdbc.md);

* `db/springtx` - Spring transactions: commits and rollbacks of the transaction managers, their outcome and rollback
cause (Probe Group `spring.tx`); Module Triggers: `org.springframework.transaction`,
`org.springframework.jdbc.datasource`, `org.springframework.orm`, `org.springframework.jms.connection`,
`org.springframework.kafka.transaction`, `org.springframework.amqp.rabbit.transaction`; options:
[spring.tx](../probes/spring.tx.md);

* `ldap` - JNDI LDAP client tracing; Module Triggers: `javax.naming.directory.InitialDirContext`,
`javax.naming.spi.NamingManager`; options: [LDAP](../probes/ldap.md);

* `ldap/spring` - Spring LDAP tracing (`LdapTemplate` and every other `LdapOperations`, `ContextSource` binds); Module
Trigger: `org.springframework.ldap`; options: [LDAP](../probes/ldap.md);

* `libs/unboundid` - UnboundID LDAP SDK tracing; Module Trigger: `com.unboundid.ldap`; options: [LDAP](../probes/ldap.md);

* `security` - Spring Security authentication outcomes (OAuth2, SAML2, CAS, Kerberos and WebAuthn included),
authorization decisions, token and ticket validation as Span attributes and metrics (Probe Group `security`); Module Triggers: `org.springframework.security`,
`org.apereo.cas.client`; options: [Security](../probes/security.md);

### Libraries and languages

* `libs/spring` - creates `libs/spring5`, which registers the hooks for Spring 5, 6 and 7 (the key `spring.version`
is obsolete: it is ignored, with one warning when set); Module Trigger: `org.springframework`;
options: [Spring](../libs/spring.md);

* `libs/spring5` - no Probes of its own, only obsolete keys (clients: `http/spring-client`, MVC: `http/spring-mvc`,
RabbitMQ: `messaging/rabbit`); no Module Trigger, created by `libs/spring`; options: [Spring](../libs/spring.md);

* `libs/sslbundle` - days until the certificates of Spring Boot SSL bundles expire (Probe Group `tls`); Module Trigger:
`org.springframework.boot.ssl.`; options: [tls](../probes/tls.md);

* `spring/async` - Spring `@Async` calls (Spring Framework 6.0 to 7.1) as `async` child Spans of the Span that made them,
on any executor and on virtual threads, gauges of Spring's thread pools and a counter of rejected tasks (Probe Group
`async`); Module Triggers: `org.springframework.aop.interceptor`, `org.springframework.scheduling.concurrent`,
`org.springframework.core.task`; options: [async](../probes/async.md);

* `spring/scheduling` - runs of Spring `@Scheduled` methods (Spring Framework 6.0 to 7.1), reactive ones included, as `job`
Spans, with their duration, errors and last success (Probe Group `jobs`); Module Trigger: `org.springframework.scheduling`;
options: [jobs](../probes/jobs.md);

* `spring/task` - executions of Spring Cloud Task 3.0 to 5.1 applications as `job` Spans, with their execution id and exit
code, and the job metrics (Probe Group `jobs`); Module Trigger: `org.springframework.cloud.task`; options:
[jobs](../probes/jobs.md);

* `spring/batch` - job runs and steps of Spring Batch 5.0 to 6.1 as `job` Spans, with their status, the item, commit and
rollback counts of each step, and job and step metrics (Probe Group `jobs`); Module Trigger:
`org.springframework.batch`; options: [jobs](../probes/jobs.md);

* `spring/lifecycle` - Spring Boot's started and ready times, ready flag, liveness and readiness, and the status and check
duration of each health contributor, as metrics (Probe Group `spring.lifecycle`); Module Trigger:
`org.springframework.boot`; options: [spring.lifecycle](../probes/spring.lifecycle.md);

* `spring/cloud` - Spring Cloud: OpenFeign client calls as `http` client Spans that name the Feign interface method,
the Spring Cloud Gateway route id on server Spans with a request metric per route, and the Spring Cloud Stream binding
name on consumer and outbound handler Spans (Probe Group `cloud`), creates `http`; Module Triggers: `feign`,
`org.springframework.cloud.openfeign`, `org.springframework.cloud.stream`, `org.springframework.cloud.gateway`;
options: [cloud](../probes/cloud.md);

* `spring/integration` - Spring Integration: message handlers, message-driven inbound adapters and gateways, pollers and
gateway interfaces as `integration` Spans, with metrics of handlers, polls and reply timeouts (Probe Group
`integration`); Module Trigger: `org.springframework.integration`; options: [integration](../probes/integration.md);

* `spring/resilience` - the retried operations of spring-retry and of Spring Framework 7 (`@Retryable`,
`RetryTemplate`): attempts and outcome as `retry.*` attributes of the current Span and `retry.*` metrics, and the
`concurrency_limit.*` metrics of `@ConcurrencyLimit` (Probe Group `resilience`); Module Triggers: `org.springframework.retry`, `org.springframework.core.retry`,
`org.springframework.resilience`; options: [resilience](../probes/resilience.md);

* `spring/startup` - the startup of a Spring Boot application: each `SpringApplication.run` as one `startup` Span with its
Call Tree (Optional Probe Group `spring.startup`, off by default); Module Trigger: `org.springframework.boot`;
options: [spring.startup](../probes/spring.startup.md);

* `libs/quartz` - runs of Quartz jobs, their schedule delay and misfires (Probe Group `jobs`); Module Trigger: `org.quartz`;
options: [jobs](../probes/jobs.md);

* `libs/graphql` - Spring GraphQL executions on GraphQL Java (Probe Group `graphql`); Module Trigger:
`org.springframework.graphql`; options: [GraphQL](../probes/graphql.md);

* `libs/grpc` - grpc-java server and client calls (Probe Group `grpc`); Module Trigger: `io.grpc`;
options: [gRPC](../probes/grpc.md);

* `libs/rsocket` - RSocket requesters and responders of rsocket-core with Spring Messaging (Probe Group `rsocket`);
Module Triggers: `io.rsocket`, `org.springframework.messaging.rsocket`; options: [RSocket](../probes/rsocket.md);

* `libs/websocket` - Spring WebSocket and STOMP messages, Reactor Netty WebSocket frames and the open-session gauge
(Probe Group `websocket`); Module Triggers: `org.springframework.web.socket`, `org.springframework.web.reactive.socket`,
`org.springframework.messaging.simp`, `reactor.netty.http.server`; options: [WebSocket](../probes/websocket.md);

* `libs/springai` - Spring AI chat and embedding model calls as `http` client Spans with `gen_ai.*` attributes, and token
counts (Probe Group `ai`), creates `http`; Module Trigger: `org.springframework.ai`; options: [AI](../probes/ai.md);

* `libs/resilience4j` - Resilience4j circuit breakers as `breaker` Spans with `breaker.*` metrics and a state gauge, its
retried operations as `spring/resilience` shows them, and the `bulkhead.*` and `ratelimiter.*` metrics of its semaphore
Bulkheads and RateLimiters (Probe Group `resilience`); Module Trigger: `io.github.resilience4j`;
options: [resilience](../probes/resilience.md);

* `libs/hystrix` - Netflix Hystrix commands as `breaker` Spans, and `breaker.calls` (Probe Group `resilience`); Module
Trigger: `com.netflix.hystrix`; options: [resilience](../probes/resilience.md);

* `lang/clojure` - Clojure support (tracer exclusions, Zabbix metadata tag); Module Trigger: `clojure`;
no options page;

* `lang/groovy` - Groovy support (Zabbix metadata tag); Module Triggers: `groovy`, `org.codehaus.groovy`;
no options page;

* `logging` - counters of the log events Logback and Log4j2 dispatch, by level (Probe Group `logging`); Module Triggers:
`ch.qos.logback.classic.`, `org.apache.logging.log4j.core.`; options: [logging](../probes/logging.md);
