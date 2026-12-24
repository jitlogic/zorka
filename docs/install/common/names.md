---
layout: docs
title: "Attribute and Metric Names"
short: "Names"
comment: "attributes, attribute values, Trace Types, metrics and Zabbix keys that zorka uses and the names of its own"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 120
---

The names that the agent puts on Spans and metrics follow the OpenTelemetry semantic conventions, release 1.37.0.
Where the conventions have no name for something, zorka uses a name of its own. This page lists those names of our own,
and the Trace Types, so that dashboards and queries can rely on them. A name that is on the OpenTelemetry list
(`url.path`, `db.system.name`, `messaging.system`, `rpc.system`, `code.function.name`, ...) is not repeated here; see the
semantic conventions of that release.

## Attributes

Attributes of a Span that are not OpenTelemetry names.

* `component`: the Trace Type of the Span; zico selects the icon and the description of a Span by it.

* `span.kind`: how the Span takes part in the exchange, the technology attribute of Trace Type `http`.

* `job.system`: the scheduler or batch framework that runs a job, the technology attribute of Trace Type `job`.

* `job.name`: the name of the job, shown by zico for Trace Type `job` when there is no `job.step.name`.

* `integration.endpoint`: the endpoint of an integration flow, shown by zico for Trace Type `integration`.

* `integration.route`: the route of an integration flow, shown by zico when there is no endpoint.

* `mail.operation`: what a mail Span does (send, receive), shown by zico for Trace Type `mail`.

* `mail.message.count`: the number of messages of a send, on its `mail` Span: the length of the array given to the send, else 1 (see `mail`).

* `breaker.system`: the library that provides a circuit breaker, retry or limit, the technology attribute of Trace Type `breaker`.

* `breaker.name`: the name of the circuit breaker, shown by zico for Trace Type `breaker`.

* `app.operation`: the name of a business operation, shown by zico for Trace Type `app`, and for a Span of any other
  Trace Type that has none of the attributes of its type.

* `zorka.links`: links of the Span to other traces, as `<traceId>-<spanId>` pairs separated by spaces, at most 16.

* `zorka.links.dropped`: the number of links that did not fit under the limit of `zorka.links`.

* `job.group`: the group of the job (Quartz job group).

* `job.description`: the description of the job.

* `job.instance.id`: the id of this firing of the job.

* `job.recovering`: whether the job runs as recovery after a failure of the scheduler.

* `job.refire_count`: how many times this firing of the job was refired.

* `job.fire_time`: the time the job fired.

* `job.scheduled_time`: the time the job was scheduled to fire.

* `job.next_fire_time`: the time the job fires next.

* `job.quartz.durable`: Quartz: whether the job stays stored without triggers.

* `job.quartz.persist_data`: Quartz: whether the job data is persisted after the execution.

* `job.quartz.volatile`: Quartz: whether the job is volatile (Quartz 1.x).

* `job.quartz.concurrency_disallowed`: Quartz: whether concurrent executions of the job are disallowed.

* `job.quartz.stateful`: Quartz: whether the job is stateful (Quartz 1.x).

* `job.execution.id`: the id of the execution of a Spring Batch job or a Spring Cloud Task, as in its repository.

* `job.status`: the final status of a Spring Batch job or step: `COMPLETED`, `FAILED`, `STOPPED` and the other values of `BatchStatus`.

* `job.exit_status`: the exit code of a Spring Batch job or step, which the application can set.

* `job.exit_code`: the exit code of a Spring Cloud Task execution; 0 is a success.

* `job.step.name`: the name of a step of a job, on the Span of the step, shown by zico for Trace Type `job`; also a label of the `job.step.*` metrics.

* `job.step.read_count`: the items a Spring Batch step read.

* `job.step.write_count`: the items the step wrote.

* `job.step.filter_count`: the items the processor of the step filtered out.

* `job.step.skip_count`: the items the step skipped after an error in reading, processing or writing.

* `job.step.commit_count`: the transactions the step committed.

* `job.step.rollback_count`: the transactions the step rolled back.

* `job.step.item.outcome`: what became of the items of a step, a label of `job.step.items`: `read`, `written`, `filtered` or `skipped`.

* `job.schedule.delay`: Quartz: how long after its planned time the job started, in milliseconds.

* `ldap.base_dn`: search base of an LDAP search (the distinguished name the search starts from), set on `db` Spans of LDAP searches only.

* `db.response.affected_rows`: rows changed by a SQL statement: the update count an execution returned, or the sum of the known counts of a batch.

* `elasticsearch.bulk.failed_items`: the items of an Elasticsearch `bulk` response that carry an error, on the `db`
  Span of a sync bulk call with such items.

* `breaker.group`: the group of a circuit breaker command (Hystrix command group).

* `camel.context.name`: the name of the Apache Camel context a Span runs in.

* `integration.redelivery.count`: how often Camel's error handler redelivered an exchange, on its `integration` route Span when above 0 (OpenTelemetry has no attribute for it).

* `integration.component.type`: the type Spring Integration gives a component (`service-activator`, `transformer`, `message-producer`, `inbound-channel-adapter`, `file:outbound-channel-adapter`, ...), `gateway` for a messaging gateway interface, on its `integration` Span (see `integration`).

* `integration.poll.result`: what a poll of a Spring Integration poller found, a label of `integration.poll.count`: `empty` or `messages`.

* `stream.binding.name`: the name of the Spring Cloud Stream binding a message goes through (`kafkaIn-in-0`, an output binding of `StreamBridge`), equal to the name of its destination when the binding has no `destination` of its own: on the consumer Span of a message a binder delivers and on the `integration` Span of the binder's outbound handler (see `cloud`).

* `gateway.route.id`: the id of the Spring Cloud Gateway route that matched a request, on its `http` server Span, and the label of `gateway.route.request.duration` (see `cloud`). It is no URI template, so it is never `http.route`.

* `messaging.message.body`: the text of a message, captured with `jms.fetch.text`.

* `messaging.jms.message.timestamp`: JMS: the time the message was handed to the provider (`JMSTimestamp`).

* `messaging.jms.message.delivery_mode`: JMS: the delivery mode of the message (`JMSDeliveryMode`).

* `messaging.jms.message.redelivered`: JMS: whether the message is redelivered (`JMSRedelivered`).

* `messaging.jms.message.delivery_count`: JMS: the delivery attempt of the message (`JMSXDeliveryCount`), when the
  provider sets it.

* `messaging.jms.message.type`: JMS: the type of the message (`JMSType`).

* `messaging.jms.message.priority`: JMS: the priority of the message (`JMSPriority`).

* `messaging.jms.message.expiration`: JMS: the expiration time of the message (`JMSExpiration`).

* `messaging.jms.message.map.<key>`: JMS: an entry of a map message, captured with `jms.fetch.map`; `<key>` is the name of the entry (the prefix is `jms.fetch.map.prefix`).

* `messaging.jms.message.property.<key>`: JMS: a property of the message, captured with `jms.fetch.props`; `<key>` is the name of the property (the prefix is `jms.fetch.props.prefix`).

* `zorka.call.arg.<key>`: an argument of an intercepted call, captured with `ejb.params` and by Spring MVC handlers; `<key>` is its position, from 0 (the prefix of `ejb.params` is `ejb.params.prefix`).

* `zorka.call.result`: the result of an intercepted call, captured with `ejb.params` and by Spring MVC handlers.

* `zorka.tag`: a classifier set by the `*.tags` settings (`ejb.tags`, `http.tags.N`); a label of `zorka.tag.duration`.

* `zorka.tag.group`: the feature whose classifier `zorka.tag` is (`sql`, `ejb`, `http`); a label of `zorka.tag.duration`.

* `servlet.info`: the description of a generic servlet (`getServletInfo()`), on the Span of a servlet that no container Module traces.

* `http.request.cookie.<key>`: a cookie of the request, one attribute per cookie name (`http.cookies.iprefix` sets the prefix).

* `http.response.cookie.<key>`: a cookie of the response, one attribute per cookie name (`http.cookies.oprefix` sets the prefix).

* `http.request.param.<key>`: a parameter of the request, one attribute per parameter name (`http.params.prefix` sets the prefix).

* `http.response.reason_phrase`: the reason phrase of the status line an HTTP client received.

* `http.request.body.media_type`: the media type (`type/subtype`, without parameters) of a request body that Spring MVC message converters or WebFlux and WebClient codecs read or wrote, on the server or client `http` Span.

* `http.response.body.media_type`: the same for a response body, on the server `http` Span.

* `http.request.body.codec_duration`: the time in seconds spent reading (server) or writing (client) a request body in Spring MVC message converters or WebFlux and WebClient codecs; the sum of all codec calls of the body.

* `http.response.body.codec_duration`: the same for writing a response body (server).

* `soap.request.envelope`: the SOAP envelope of a request, captured by Axis2 when `soap.fetch.xml.in` is on.

* `soap.action`: the SOAPAction of a SOAP request.

* `messaging.rabbitmq.message.delivery_mode`: the delivery mode of a RabbitMQ message.

* `messaging.rabbitmq.message.content_type`: the content type of a RabbitMQ message.

* `messaging.rabbitmq.message.priority`: the priority of a RabbitMQ message.

* `messaging.rabbitmq.message.header.<key>`: a header of a RabbitMQ message, one attribute per header name.

* `messaging.rabbitmq.message.returned`: `true` on the `settle` Span of a RabbitMQ publisher confirm when the broker returned the message as unroutable (it is still acked).

* `messaging.rabbitmq.message.return_code`: the reply code of the broker's return (`312` for `NO_ROUTE`) on the `settle` Span of a returned message.

* `messaging.rabbitmq.confirm.cause`: the cause of a RabbitMQ publisher nack as spring-rabbit gives it (for example `channel closed` for the nacks of a channel shutdown), on the `settle` Span.

* `spring.data.operation`: the Spring Data template or repository operation on whose thread a store Span begins.

* `spring.data.entity.name`: the simple name of the entity class: of a Spring Data R2DBC template operation; of a Data JDBC aggregate operation (absent when only an `Iterable` is given), on the Span around it and the JDBC Spans inside it; and of a Data REST request, on its HTTP server Span; also a label.

* `spring.r2dbc.api`: the Spring API an R2DBC statement was made through: `entity_template` (`R2dbcEntityTemplate`) or `database_client` (`DatabaseClient`, and template operations that make their statement later).

* `zorka.db.async.outcome`: how an asynchronous database statement ended, on its `db` Span: `complete`, `error`, or `cancel` when the application stopped reading before the end (`Flux.next()`, `take(n)`).

* `rpc.rsocket.interaction`: the RSocket interaction of an `rpc` Span of the `rsocket` Probe Group:
`request_response`, `fire_and_forget` or `request_stream`.

* `spring.mvc.view.name`: the view of a Spring MVC response: the view name (`mvc/greeting`); `redirect` or `forward` for a name that starts with `redirect:` or `forward:` (the rest can carry URLs, ids and query strings); the simple class name of a `View` object that has no name.

* `spring.mvc.view.render_duration`: the time in seconds Spring MVC spent in `DispatcherServlet.render`, view resolution included (a double).

* `zorka.http.async.outcome`: how an async server request ended, on its `http` server Span: `complete`, `error` or `abort` (cancel or client abort); servlet async (Tomcat, Jetty, Undertow) adds `timeout`. Set by the terminal event that ended the request (see `http.server`).

* `http.response.streaming`: `true` on the `http` server Span of a streaming response (SSE, a Spring MVC `ResponseBodyEmitter` or `SseEmitter`, a streaming WebFlux `Flux`), set when the stream starts; such a request is recorded in `http.server.stream.duration`, not in `http.server.request.duration`.

* `http.response.stream.events`: the number of events of a streaming response, on its `http` server Span: MVC emitter sends, WebFlux SSE events or encoded stream elements.

* `http.response.stream.size`: the bytes of a streaming response known without serializing, on its `http` server Span: MVC: `CharSequence` (UTF-8) and `byte[]` parts of each send, SSE field text included, objects not counted; WebFlux: the encoded element buffers and `CharSequence` SSE data, no SSE framing. Not the exact bytes on the wire.

* `http.response.stream.close`: how a streaming response ended, on its `http` server Span and as a label of `http.server.stream.duration`: `complete`, `error`, `timeout` or `disconnect`.

* `netty.eventloop.group`: label of `netty.eventloop.pending_tasks`: the thread-name prefix of a Reactor Netty loop group (`reactor-http-nio`).

* `graphql.operation.error_count`: the number of errors in the result of a GraphQL execution, on its `graphql` Span when there is at least one (OpenTelemetry has no attribute for it).

* `http.client.connection.pool.name`: label of the HTTP client pool gauges: the name of the pool (its connection manager), `<SimpleClassName>@<identityHashCode hex>` unless the library names it.

* `tomcat.connector.name`: label of the `tomcat.*` gauges: the name of the Tomcat connector (its endpoint: `http-nio-8080`; `http-nio-auto-1` for port 0).

* `jetty.server.name`: label of the `jetty.thread.*` gauges: `jetty-<local port of the server's first connector>`.

* `jetty.connector.name`: label of `jetty.connection.count`: the connector's name when it has one, else `jetty-<local port>`.

* `undertow.worker.name`: label of the `undertow.thread.*` gauges: the name of the XNIO worker (`XNIO-1`).

* `undertow.listener.name`: label of the `undertow.connection.*` gauges: `undertow-<port>` of the listener.

* `tls.bundle.name`: label of `tls.certificate.expiry`: the name of the Spring Boot SSL bundle.

* `executor.name`: the executor that ran an `@Async` call, on its `async` Span: the bean name, else the thread-name prefix without a trailing `-`, else the name of the thread without its number (see `async`); also the label of the `executor.*` metrics.

* `async.queue.wait`: milliseconds an `@Async` call waited between its submission and its start, on its `async` Span; on that of a reactive MongoDB command, the wait for its connection (see `mongodb`).

* `cache.name`: the name of a Spring cache (`Cache.getName()`), on the current Span of a counted cache call, the last call of the Span winning; also a label of `cache.requests` and `cache.operations` (see `cache`). OpenTelemetry has no cache convention.

* `cache.result`: the result of the last cache request of a Span, `hit` or `miss`; also a label of `cache.requests`.

* `cache.operation.name`: the kind of a cache write, `put`, `evict` or `clear`; a label of `cache.operations` only, not a Span attribute.

* `jpa.operation`: the `EntityManager` operation (`find`, `getReference`, `persist`, `merge`, `remove`, `refresh`, `lock`, `flush`) that a JDBC Span was run by, the outermost one; absent on statements run outside one, as at the flush of a commit (see `jpa`). OpenTelemetry has no JPA convention.

* `jpa.persistence_unit.name`: the persistence unit of the flushed Hibernate session factory; a label of `hibernate.flush.duration` only, not a Span attribute.

* `jpa.lock.failure_kind`: `optimistic`, `pessimistic` or `timeout`, from the class of the JPA lock exception; a label of `jpa.lock.failures` only, not a Span attribute.

* `hibernate.session.statements`: the statements and JDBC batches a Hibernate session executed (Hibernate's "JDBC statements executed"), on the Span the session closes in.

* `hibernate.session.flushes`: the flushes of a Hibernate session that had work, on the Span the session closes in.

* `hibernate.session.entities`: the entities a Hibernate session manages when it closes, on the Span it closes in.

* `mybatis.statement.id`: the id of the MyBatis mapped statement (`<mapper interface>.<method>`, for XML `<namespace>.<id>`), on the JDBC `db` Spans the statement runs; also the label of `mybatis.statement.duration` (see `mybatis`). OpenTelemetry has no MyBatis convention.

* `spring.jdbc.operation`: the `JdbcTemplate`, `NamedParameterJdbcTemplate` or `JdbcClient` method that a JDBC Span was run by, the outermost one (`JdbcTemplate.queryForObject`, `JdbcClient.list`, see `spring.jdbc`); absent on statements run outside one. OpenTelemetry has no convention for it.

* `spring.tx.outcome`: `commit` or `rollback`, how the last physical Spring transaction completed on this Span ended (see `spring.tx`); label of `spring.tx.completion.duration`.

* `spring.tx.rollback_cause`: the class name of the exception that caused a Spring transaction to roll back, on the same Span; absent on a rollback without one. With several rollbacks on a Span, that of the last one that had a cause.

* `spring.availability.type`: label of `spring.application.availability`: `liveness` or `readiness`, the two availability states of Spring Boot (see `spring.lifecycle`).

* `spring.health.contributor`: label of the `spring.health.*` metrics: the health indicator, named after its class without a trailing `HealthIndicator`, first letter lower case (`diskSpace`); it may differ from the key of `/actuator/health` (see `spring.lifecycle`).

* `spring.data.repository.name`: the simple name of the Spring Data repository interface, on the `db` Span of a synchronous repository call, on the JDBC Spans run inside it and on the HTTP server Span of a Data REST request; also a label. OpenTelemetry has no repository convention.

* `spring.data.repository.method`: the repository method that was called, on the Span of the call and the JDBC Spans run inside it; also a label.

* `spring.data.query.kind`: what a repository call ran: `derived` (from the method name), `declared` (a query string), `native`, `named` or `procedure`, `other` for a query object of another kind, `fragment` for a method of the base class (CRUD) or of a custom implementation.

* `spring.data.statement.count`: the JDBC executions run inside a repository call; absent when there were none.

* `spring.data.aggregate.operation`: the outermost Data JDBC aggregate operation (`save`, `findById`, ...), on the same Spans; also a label.

* `messaging.amqp.disposition`: the outcome of an AMQP 1.0 delivery: on a settle Span the peer's outcome (`accepted`, `rejected`, `released`, `modified`, `transactional`; `settled` without one, or when the application settled first; only `rejected`, `released` and `modified` are errors), `presettled` on the publish Span of a pre-settled send; on a consumer Span the disposition the application or the listener container gave (`accepted`, `released`, `rejected`, `modified`). Probe Group `rabbit` (RabbitMQ AMQP 1.0 client) sets it on the `process` root: `accepted`, `discarded` or `requeued` (the latter two are errors).

* `messaging.pulsar.message.redelivery_count`: Pulsar: how often a message was delivered before (`Message.getRedeliveryCount()`), on its `process` or `receive` Span when above 0 (OpenTelemetry has no attribute for it).

* `messaging.kafka.delivery_attempt`: Kafka: the attempt number of a record on its `process` Span, 1 plus the failed attempts the agent saw for the same group, topic, partition and offset in this process (OpenTelemetry has no attribute for it).

* `messaging.kafka.dead_letter`: Kafka: `true` on the `process` Span in which a Spring Kafka `DeadLetterPublishingRecoverer` published the failed record to its dead-letter topic (OpenTelemetry has no attribute for it).

* `security.authentication.mechanism`: how a Spring Security authentication was attempted, from the class of the request token: `password` (form login and HTTP Basic alike), `bearer`, `pre_authenticated`, `remember_me`, `one_time_token`, `anonymous`, `oauth2_login`, the Authorization Server's `oauth2_client_authentication`, `oauth2_authorization`, `oauth2_authorization_code`, `oauth2_client_credentials`, `oauth2_refresh_token`, `oauth2_device_code`, `oauth2_token_exchange`, `oauth2_device_authorization`, `oauth2_introspection`, `oauth2_revocation` and `oidc`, `saml2`, `cas`, `kerberos`, `webauthn` or `other`; on the current Span (the `http` server Span in the filter chain) and label of `security.authentication.duration`. OpenTelemetry has no authentication convention.

* `security.authentication.outcome`: the outcome of that authentication, on the current Span: `success`, `failure` (an exception) or `none` (no result).

* `security.authentication.failure_reason`: the class name of the exception of a failed authentication (`org.springframework.security.authentication.BadCredentialsException`), or the protocol error code of an OAuth 2.0 or SAML 2.0 failure when it is a known one (`invalid_client`, `invalid_signature`), on the current Span.

* `security.authorization.decision`: set on the current Span only when a Spring Security authorization decision is `denied`, so a later grant never clears it; label of `security.authorization.decisions` with `granted`, `denied`, `abstain` (no decision) and `error`.

* `security.token.type`: the kind of token or ticket validated: `jwt`, `opaque`, `kerberos` (on the current Span) or `cas` (on the client Span of the validation call); label of `security.token.validation.duration`.

* `security.token.outcome`: the outcome of the token or ticket validation, on the same Span: `valid`, `invalid` (a bad, expired or inactive token, a refused ticket) or `error` (any other failure, such as a failed key fetch).

* `security.oauth2.grant_type`: the OAuth 2.0 grant type (`client_credentials`, `authorization_code`, `refresh_token`, …) of an Authorization Server grant, on the current Span, and of a token request, on the client Span of the token endpoint call.

* `security.webauthn.registration.outcome`: the outcome of a WebAuthn credential registration, on the current Span: `success` or `failure` (an exception).

* `logging.level`: the level of a log event, a label of `logging.events` only, not a Span attribute: `fatal`, `error`, `warn`, `info`, `debug` or `trace`.

* `retry.system`: the library that ran a retried operation, on the current Span (see `resilience`); also a label of the `retry.*` metrics.

* `retry.name`: the retried operation: the label of spring-retry's `@Retryable` (`unnamed` for a `RetryTemplate` the application calls itself), the shortened `Retryable` name of Spring Framework's retry, the instance name of a Resilience4j `Retry`; on the current Span and a label of the `retry.*` metrics.

* `retry.attempts`: how many times the operation was attempted, the first attempt included, on the current Span.

* `retry.outcome`: how the retried operation ended, on the current Span and a label of `retry.calls`: `success`, `exhausted` (no attempt succeeded) or `recovered` (a recovery callback answered for the exhausted operation).

* `breaker.state`: the state of a circuit breaker when the call asked it for permission, on its `breaker` Span: `closed`, `open`, `half_open`, `disabled`, `forced_open` or `metrics_only` (see `resilience`); as a label of `breaker.transitions` the state the breaker changed to.

* `breaker.outcome`: how a call through a circuit breaker ended, on its `breaker` Span and a label of `breaker.calls`: `success`, `error` (the call threw, or its result counts as a failure) or `rejected` (the breaker did not let it run).

* `concurrency_limit.name`: a method limited by `@ConcurrencyLimit` of Spring Framework (`<Class>.<method>`, or `<Class>` for an annotation on the class), a label of the `concurrency_limit.*` metrics (see `resilience`).

* `concurrency_limit.outcome`: whether a call of a `@ConcurrencyLimit` method was admitted, a label of `concurrency_limit.calls`: `permitted` or `rejected`.

* `bulkhead.name`: the instance name of a Resilience4j `Bulkhead`, a label of the `bulkhead.*` metrics.

* `bulkhead.outcome`: whether a Resilience4j `Bulkhead` admitted a call, a label of `bulkhead.calls`: `permitted` or `rejected`.

* `ratelimiter.name`: the instance name of a Resilience4j `RateLimiter`, a label of the `ratelimiter.*` metrics.

* `ratelimiter.outcome`: whether a Resilience4j `RateLimiter` gave the permission asked for, a label of `ratelimiter.calls`: `permitted` or `rejected`.

## Attribute values

* `rpc.system=ejb`: `rpc.system` of an Enterprise JavaBeans call.

* `rpc.system=rsocket`: `rpc.system` of an RSocket request (requester and responder); OpenTelemetry has no value for
RSocket.

* `job.system=quartz`: `job.system` of a Quartz job.

* `job.system=spring.scheduling`: `job.system` of a run of a Spring `@Scheduled` method.

* `job.system=spring.batch`: `job.system` of a run of a Spring Batch job or step.

* `job.system=spring.cloud.task`: `job.system` of an execution of a Spring Cloud Task application.

* `breaker.system=hystrix`: `breaker.system` of a Hystrix command.

* `db.system.name=ldap`: the value of `db.system.name` on `db` Spans and metrics of LDAP calls (OpenTelemetry has no name for LDAP).

* `db.system.name=sap.ase`: the value of `db.system.name` for SAP ASE (Sybase) JDBC URLs (`jdbc:sybase:`, `jdbc:jtds:sybase:`; OpenTelemetry has no name for it).

* `db.system.name=hazelcast`: the value of `db.system.name` on Spans and metrics of Hazelcast data-structure calls.

* `db.system.name=infinispan`: the value of `db.system.name` on Spans and metrics of Infinispan cache calls.

* `messaging.destination.name=(temporary)`: the value of the metric label `messaging.destination.name` for a temporary or anonymous destination (a JMS temporary queue, a server-named RabbitMQ reply queue), whose real name differs per connection; Spans keep the real name and set `messaging.destination.temporary` or `messaging.destination.anonymous`.

* `network.protocol.name=rabbitmq-stream`: the value of `network.protocol.name` on `messaging` Spans of RabbitMQ Streams (stream-client and spring-rabbit-stream); OpenTelemetry has no value for the stream protocol, and the Spans carry no `network.protocol.version`.

* `zorka.http.async.outcome=complete`: the async server request completed: a servlet async request was completed by the application, or the response of a WebFlux request was written.

* `zorka.http.async.outcome=timeout`: the container's async timeout ended the servlet async request.

* `zorka.http.async.outcome=error`: an error ended the async server request (for WebFlux: a handler or write error).

* `zorka.http.async.outcome=abort`: the client went away before the response completed (for servlet async: an I/O error), or the async server request was cancelled.

* `http.response.stream.close=complete`: the stream completed (and no send failed with an I/O error).

* `http.response.stream.close=error`: an error ended the stream.

* `http.response.stream.close=timeout`: the servlet container's async timeout ended the stream.

* `http.response.stream.close=disconnect`: the client went away: a servlet client abort or a send that failed with an `IOException`, a WebFlux cancel.

* `messaging.system=amqp`: `messaging.system` of an AMQP 1.0 client (Qpid ProtonJ2, the Spring AMQP client); OpenTelemetry has no value for AMQP 1.0.

* `error.type=reply_timeout`: a call of a Spring Integration gateway got no reply in time: no reply at all, or a `MessageTimeoutException`.

* `retry.system=spring.retry`: `retry.system` of an operation of spring-retry.

* `retry.system=spring.framework`: `retry.system` of an operation of Spring Framework's retry (7.0 and later).

* `retry.system=resilience4j`: `retry.system` of an operation of a Resilience4j `Retry`.

* `breaker.system=resilience4j`: `breaker.system` of a call through a Resilience4j `CircuitBreaker`.

## Metrics

The names of metrics, labels and attributes that an application declares with the annotations of `zorka-annotations` are its
own and are not listed here.

* `jvm.thread.started`: the number of threads the JVM has started since it began, a counter (OpenTelemetry has no metric for it; `jvm.thread.count` is the current number).

* `job.duration`: the duration in seconds of jobs, by `job.system` and `job.name` (Zabbix family `job`).

* `job.last_success.time`: when the last run of a job without an error ended, in seconds since 1970-01-01 UTC, by `job.system` and `job.name` (a gauge; Zabbix family `job.last_success.time`).

* `job.step.duration`: the duration in seconds of the steps of jobs, by `job.name` and `job.step.name` (Zabbix family `job.step.duration`).

* `job.step.items`: the items the steps of jobs handled (`{item}`), by `job.name`, `job.step.name` and `job.step.item.outcome` (a counter; Zabbix family `job.step.items`).

* `job.schedule.delay`: the time in seconds from the planned to the actual start of jobs, by `job.system` and `job.name` (Zabbix family `job.schedule.delay`).

* `job.misfires`: misfires of a job's triggers; one misfire can stand for several planned runs; by `job.system` and `job.name` (a counter; Zabbix family `job.misfires`).

* `jaxrs.server.request.duration`: the duration of a JAX-RS (Jersey, CXF REST) server request in seconds, per HTTP method; a histogram with an error count.

* `soap.server.request.duration`: the duration of a SOAP service call (Axis2, CXF) in seconds, per `rpc.service` and `rpc.method`.

* `netty.eventloop.pending_tasks`: the tasks waiting in the loops of a Reactor Netty event-loop group, per `netty.eventloop.group` (a gauge; server and client share the loops).

* `netty.server.connection.count`: the open connections of a Reactor Netty server, per `server.port` (a gauge).

* `graphql.server.request.duration`: the duration in seconds of Spring GraphQL executions, by `graphql.operation.type` and `graphql.operation.name` (`(anonymous)` for an unnamed operation or none selected; Zabbix family `graphql.server`).

* `integration.route.duration`: the duration in seconds of exchanges in Apache Camel routes, from the entry into the first route to the completion of the exchange, by `integration.route` (the route id) and `error.type` (Zabbix family `integration.route`).

* `integration.handler.duration`: the duration in seconds of the calls of Spring Integration message handlers (`AbstractMessageHandler`), nested handlers on the same thread included, by `integration.endpoint` (the endpoint's bean name) and `error.type` (the class of the root cause; Zabbix family `integration.handler`).

* `integration.poll.count`: the number of polls of Spring Integration pollers that did not fail (`{poll}`), by `integration.endpoint` and `integration.poll.result` (a counter; Zabbix family `integration.poll`).

* `integration.gateway.timeouts`: the number of calls of Spring Integration gateways without a reply in time (`{timeout}`), by `integration.endpoint` (a counter; Zabbix family `integration.gateway`).

* `gateway.route.request.duration`: the duration in seconds of the requests that matched a route of Spring Cloud Gateway (WebFlux or Server MVC), the whole server request as in `http.server.request.duration`, by `gateway.route.id` (Zabbix family `gateway.route`).

* `mail.client.operation.duration`: the duration in seconds of outgoing mail sends (the outermost call of Spring's `MailSender` or of `Transport`), by `server.address` (absent when unknown) and `error.type` (the class of the thrown exception; Zabbix family `mail.client`).

* `http.server.stream.duration`: the duration in seconds of streaming server responses, from the start of the stream to the request's terminal event, by `http.request.method`, `http.route` (`(unmatched)` without one) and `http.response.stream.close` (Zabbix family `http.server.stream`). Streaming requests are not in `http.server.request.duration`.

* `security.authentication.duration`: the duration in seconds of Spring Security authentications (`AuthenticationManager.authenticate`, the outermost on a thread), by `security.authentication.mechanism`; failures are its errors with `error.type` = `security.authentication.failure_reason` (Zabbix family `security.authentication`).

* `security.authorization.decisions`: Spring Security authorization decisions (a counter), by `security.authorization.decision` (Zabbix family `security.authorization`).

* `security.token.validation.duration`: the duration in seconds of bearer-token validations (JWT decode, opaque introspection) and CAS and Kerberos ticket validations, by `security.token.type`; invalid tokens and other failures are its errors with `error.type` = the exception class name (Zabbix family `security.token`).

* `security.webauthn.registration.duration`: the duration in seconds of WebAuthn credential registrations, without labels; failures are its errors with `error.type` = the exception class name (Zabbix family `security.webauthn`).

* `websocket.server.active_sessions`: the open WebSocket sessions of Spring WebSocket and Spring WebFlux servers (a gauge, no labels; Zabbix family `websocket.sessions`).

* `http.client.connection.max`: the most connections an HTTP client pool may hold, per `http.client.connection.pool.name` (a gauge; Zabbix family `http.client.pool`).

* `http.client.connection.pending_requests`: the requests of an HTTP client waiting for a connection of the pool, per `http.client.connection.pool.name` (a gauge; Zabbix family `http.client.pool`).

* `http.client.connection.count`: all connections (active and idle) of an HTTP client pool that cannot tell them apart (OkHttp), per `http.client.connection.pool.name` (a gauge; Zabbix family `http.client.pool`).

* `http.server.request.body.codec.duration`: the duration in seconds of the converter and codec calls that read a server request body (Spring MVC, WebFlux; Zabbix family `http.server.request.body.codec`).

* `http.server.response.body.codec.duration`: the same for the calls that write a server response body (Zabbix family `http.server.response.body.codec`).

* `http.client.request.body.codec.duration`: the duration in seconds of the codec calls that write a WebClient request body (Zabbix family `http.client.request.body.codec`).

* `tomcat.thread.count`: the threads of the thread pool of a Tomcat connector (`{thread}`), per `tomcat.connector.name` (a gauge; Zabbix family `tomcat.threads`). No series when the connector's executor is not Tomcat's pool (virtual threads).

* `tomcat.thread.busy`: the threads of a Tomcat connector's pool that run a task (`{thread}`), per `tomcat.connector.name` (a gauge; Zabbix family `tomcat.threads`). Idle threads = count − busy.

* `tomcat.thread.limit`: the most threads a Tomcat connector's pool may hold (`{thread}`), per `tomcat.connector.name` (a gauge; Zabbix family `tomcat.threads`).

* `tomcat.thread.queued`: the tasks waiting for a thread in a Tomcat connector's pool (`{task}`), per `tomcat.connector.name` (a gauge; Zabbix family `tomcat.threads`).

* `tomcat.connection.count`: the connections of a Tomcat connector (`{connection}`), per `tomcat.connector.name` (a gauge; Zabbix family `tomcat.connections`). No series while Tomcat does not count them (`maxConnections` `-1`, or a stopped connector).

* `tomcat.connection.limit`: the `maxConnections` of a Tomcat connector (`{connection}`; `-1`: unlimited), per `tomcat.connector.name` (a gauge; Zabbix family `tomcat.connections`).

* `jetty.thread.count`: the threads of the pool of a Jetty server (`{thread}`), per `jetty.server.name` (a gauge; Zabbix family `jetty.threads`).

* `jetty.thread.busy`: the threads of a Jetty server's pool that run a task (`{thread}`), per `jetty.server.name` (a gauge; Zabbix family `jetty.threads`).

* `jetty.thread.idle`: the idle threads of a Jetty server's pool (`{thread}`), per `jetty.server.name` (a gauge; Zabbix family `jetty.threads`).

* `jetty.thread.limit`: the most threads a Jetty server's pool may hold (`{thread}`), per `jetty.server.name` (a gauge; Zabbix family `jetty.threads`).

* `jetty.thread.queued`: the tasks waiting for a thread in a Jetty server's pool (`{task}`), per `jetty.server.name` (a gauge; Zabbix family `jetty.threads`).

* `jetty.connection.count`: the connections of a Jetty connector (`{connection}`), per `jetty.connector.name` (a gauge; Zabbix family `jetty.connections`).

* `undertow.thread.count`: the threads of the XNIO worker of an Undertow server (`{thread}`), per `undertow.worker.name` (a gauge; Zabbix family `undertow.threads`).

* `undertow.thread.busy`: the threads of an Undertow worker that run a task (`{thread}`), per `undertow.worker.name` (a gauge; Zabbix family `undertow.threads`). No series unless the application runs with `-Djboss.threads.eqe.statistics.active-count=true`; with it, idle threads = count − busy.

* `undertow.thread.limit`: the most threads an Undertow worker may hold (`{thread}`), per `undertow.worker.name` (a gauge; Zabbix family `undertow.threads`).

* `undertow.thread.queued`: the tasks waiting for a thread of an Undertow worker (`{task}`), per `undertow.worker.name` (a gauge; Zabbix family `undertow.threads`).

* `undertow.connection.count`: the connections of an Undertow listener (`{connection}`), per `undertow.listener.name` (a gauge; Zabbix family `undertow.connections`).

* `undertow.connection.limit`: the connection limit (high-water mark) of an Undertow listener (`{connection}`), per `undertow.listener.name` (a gauge; Zabbix family `undertow.connections`).

* `tls.certificate.expiry`: the days (`d`) until the earliest `notAfter` of the key store certificates of a Spring Boot SSL bundle, rounded down, negative once expired, per `tls.bundle.name` (a gauge; Zabbix family `tls.expiry`).

* `messaging.pulsar.nacked.messages`: the number of messages a Pulsar consumer acknowledged negatively, by `messaging.destination.name` (absent for a negative acknowledgement by message id) and `messaging.consumer.group.name` (Zabbix family `messaging.pulsar.nacked`).

* `messaging.pulsar.redelivered.messages`: the number of Pulsar messages processed or received again after an earlier delivery (redelivery count above 0), by `messaging.destination.name` and `messaging.consumer.group.name` (Zabbix family `messaging.pulsar.redelivered`).

* `messaging.kafka.consumer.lag`: the lag of Kafka consumers in messages, per `messaging.consumer.group.name` and `messaging.destination.name` (topic): the sum of the client's own per-partition `records-lag` over the partitions assigned to the consumers of this JVM, as of each consumer's last drained fetch (a gauge; Zabbix family `messaging.kafka.consumer.lag`).

* `messaging.kafka.consumer.rebalances`: the rebalances of Kafka consumers, per `messaging.consumer.group.name`, failed ones with `error.type=_OTHER` (a counter fed by the clients' `rebalance-total` and `failed-rebalance-total`; Zabbix family `messaging.kafka.consumer.rebalances`).

* `messaging.kafka.listener.failed_attempts`: the number of failed attempts of Spring Kafka listeners, by `messaging.destination.name` (the topic), `messaging.consumer.group.name` and `error.type` (the root cause of the listener's exception; Zabbix family `messaging.kafka.failed_attempts`).

* `messaging.kafka.dlt.messages`: the number of records Spring Kafka's `DeadLetterPublishingRecoverer` published to a dead-letter topic, by `messaging.destination.name` (the original topic), `messaging.consumer.group.name` and `error.type` (set when the dead-letter publish failed; Zabbix family `messaging.kafka.dlt`).

* `messaging.rabbitmq.confirms`: the publisher confirms of RabbitMQ (spring-rabbit correlated confirms), by `messaging.operation.name` (`ack`, `nack`) (a counter; Zabbix family `messaging.rabbitmq.confirms`).

* `messaging.rabbitmq.returns`: the messages the RabbitMQ broker returned to a spring-rabbit publisher as unroutable, by `messaging.destination.name` (the publish label rule: the exchange, else the routing key; `(temporary)` for reply queues) (a counter; Zabbix family `messaging.rabbitmq.returns`).

* `zorka.tag.duration`: the duration in seconds of calls, by `zorka.tag.group` and `zorka.tag` (Zabbix family `zorka.tag`), e.g. per tag of a classifier (`http.tags`).

* `executor.active`: the threads of a Spring thread pool that run a task (`{thread}`), per `executor.name` (a gauge; Zabbix family `executor`).

* `executor.pool.size`: the threads the pool holds (`{thread}`), per `executor.name` (a gauge; Zabbix family `executor`, statistic `size`).

* `executor.pool.max`: the most threads the pool may hold (`{thread}`), per `executor.name` (a gauge; Zabbix family `executor`, statistic `max`); 2147483647 for a `ThreadPoolTaskScheduler`.

* `executor.queue`: the tasks waiting in the pool's queue (`{task}`), per `executor.name` (a gauge; Zabbix family `executor`).

* `executor.completed`: the tasks the pool has completed since it was made (`{task}`), per `executor.name` (a gauge; Zabbix family `executor`).

* `executor.rejected`: the tasks a Spring executor refused with a `TaskRejectedException` (`{task}`), per `executor.name` (a counter; Zabbix family `executor.rejected`).

* `cache.requests`: requests to Spring caches (`{request}`), per `cache.name` and `cache.result` (`hit`, `miss`) (a counter; Zabbix family `cache.requests`).

* `cache.operations`: writes to Spring caches (`{operation}`), per `cache.name` and `cache.operation.name` (`put`, `evict`, `clear`) (a counter; Zabbix family `cache.operations`).

* `hibernate.flush.duration`: duration of the flushes of Hibernate sessions (seconds), per `jpa.persistence_unit.name` (a call metric with `error.type`; Zabbix family `hibernate.flush`).

* `jpa.lock.failures`: lock failures of JPA providers (`{failure}`), per `jpa.lock.failure_kind` (a counter; Zabbix family `jpa.lock.failures`).

* `mybatis.statement.duration`: duration of the calls of MyBatis mapped statements (`s`), per `mybatis.statement.id` (a call metric; Zabbix family `mybatis.statement`).

* `spring.tx.completion.duration`: duration of the physical commits and rollbacks of Spring's transaction managers (seconds), per `spring.tx.outcome` (a call metric with `error.type`; Zabbix family `spring.tx.completion`).

* `logging.events`: the log events Logback and Log4j2 dispatched to their appenders (`{event}`), per `logging.level` (a counter; Zabbix family `logging.events`; see `logging`). OpenTelemetry has no convention for it.

* `retry.calls`: retried operations (`{call}`), per `retry.system`, `retry.name` and `retry.outcome` (a counter; Zabbix family `retry.calls`); an operation that succeeds at once is counted too.

* `retry.attempts`: attempts of those operations, the first one included (`{attempt}`), per `retry.system` and `retry.name` (a counter; Zabbix family `retry.attempts`).

* `spring.application.started.time`: the seconds (`s`) Spring Boot took to start the application, as in its `Started ... in N seconds` log line (a gauge; Zabbix family `spring.application.started.time`).

* `spring.application.ready.time`: the seconds (`s`) until the application was ready to serve requests (a gauge; Zabbix family `spring.application.ready.time`).

* `spring.application.ready`: 1 once a run of the application is ready, 0 while it starts and after it failed (a gauge; Zabbix family `spring.application.ready`).

* `spring.application.availability`: 1 for a liveness of `CORRECT` or a readiness of `ACCEPTING_TRAFFIC`, else 0, per `spring.availability.type` (a gauge; Zabbix family `spring.application.availability`).

* `spring.health.status`: 1 when the last check of a health contributor found `UP`, 0 for any other status and for a thrown exception, per `spring.health.contributor` (a gauge; Zabbix family `spring.health.status`).

* `spring.health.check.duration`: duration of the checks of health contributors (seconds), per `spring.health.contributor` (a call metric with `error.type`; Zabbix family `spring.health.check.duration`).

* `spring.data.repository.invocation.duration`: duration of synchronous Spring Data repository calls (seconds), per `spring.data.repository.name` and `spring.data.repository.method` (a call metric with `error.type`; Zabbix family `spring.data.repository`).

* `spring.data.repository.reactive.invocations`: calls of reactive Spring Data repository methods (`{invocation}`), per `spring.data.repository.name` and `spring.data.repository.method` (a counter; Zabbix family `spring.data.repository.reactive`). OpenTelemetry has no convention for it.

* `spring.data.aggregate.operation.duration`: duration of the outermost Data JDBC aggregate operations (seconds), per `spring.data.entity.name` and `spring.data.aggregate.operation` (a call metric with `error.type`; Zabbix family `spring.data.aggregate`).

* `breaker.calls`: calls offered to a circuit breaker (`{call}`), per `breaker.system`, `breaker.name` and `breaker.outcome` (a counter; Zabbix family `breaker.calls`).

* `breaker.transitions`: changes of the state of a circuit breaker (`{transition}`), per `breaker.system`, `breaker.name` and `breaker.state`, the new state (a counter; Zabbix family `breaker.transitions`).

* `breaker.state`: the state of a Resilience4j circuit breaker (`{state}`), per `breaker.name` (a gauge; Zabbix family `breaker`): 0 closed, 1 open, 2 half-open, 3 disabled, 4 forced open, 5 metrics only.

* `concurrency_limit.in_progress`: calls a `@ConcurrencyLimit` method has admitted and not finished (`{call}`), per `concurrency_limit.name` (a gauge; Zabbix family `concurrency_limit`).

* `concurrency_limit.wait.duration`: the time a call of such a method waits to be admitted or rejected (seconds), per `concurrency_limit.name` (a call metric with `error.type` for a rejected call; Zabbix family `concurrency_limit.wait.duration`).

* `concurrency_limit.calls`: calls of such a method (`{call}`), per `concurrency_limit.name` and `concurrency_limit.outcome` (a counter; Zabbix family `concurrency_limit.calls`).

* `bulkhead.available_permits`: calls a Resilience4j semaphore `Bulkhead` can still admit (`{permit}`), per `bulkhead.name` (a gauge; Zabbix family `bulkhead`).

* `bulkhead.calls`: calls that asked a Resilience4j semaphore `Bulkhead` for permission (`{call}`), per `bulkhead.name` and `bulkhead.outcome` (a counter; Zabbix family `bulkhead.calls`).

* `ratelimiter.available_permits`: permissions a Resilience4j `RateLimiter` has left (`{permit}`), per `ratelimiter.name` (a gauge; Zabbix family `ratelimiter`); negative while reservations wait.

* `ratelimiter.calls`: requests for permission to a Resilience4j `RateLimiter` (`{call}`), per `ratelimiter.name` and `ratelimiter.outcome` (a counter; Zabbix family `ratelimiter.calls`).

## Zabbix key families

* `messaging.process`: keys of `messaging.process.duration`, labels `messaging.system`, `messaging.operation.name`, `messaging.destination.name`, `messaging.consumer.group.name`: `messaging.process.calls|errors|time|max|avg1|avg5|avg15|threads[<system>,<operation>,<destination>,<group>]`, `messaging.process.discovery` with macros `{#MESSAGING_SYSTEM}`, `{#MESSAGING_OPERATION_NAME}`, `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`; empty or missing arguments mean any; template `zorka_messaging.yaml`.

* `messaging.client`: keys of `messaging.client.operation.duration`, as `messaging.process`.

* `messaging.sent`: keys of `messaging.client.sent.messages` (a counter of messages), as `messaging.process`: `messaging.sent.count[<system>,<operation>,<destination>,<group>]`, `messaging.sent.discovery`.

* `messaging.consumed`: keys of `messaging.client.consumed.messages` (a counter of messages), as `messaging.sent`: `messaging.consumed.count[...]`, `messaging.consumed.discovery`.

* `messaging.kafka.consumer.lag`: `messaging.kafka.consumer.lag.value[<group>,<topic>]` (metric `messaging.kafka.consumer.lag`) and `messaging.kafka.consumer.lag.discovery` (macros `{#MESSAGING_CONSUMER_GROUP_NAME}`, `{#MESSAGING_DESTINATION_NAME}`); template `zorka_kafka.yaml`.

* `messaging.kafka.consumer.rebalances`: `messaging.kafka.consumer.rebalances.count[<group>]` (metric `messaging.kafka.consumer.rebalances`, failed rebalances included) and `messaging.kafka.consumer.rebalances.discovery` (macro `{#NAME}`); template `zorka_kafka.yaml`.

* `rpc.server`: keys of `rpc.server.duration`: `rpc.server.calls|errors|time|max|avg1|avg5|avg15|threads[<system>,<service>,<method>]`, `rpc.server.discovery`.

* `rpc.client`: the same keys for `rpc.client.duration` (labels `rpc.system`, `rpc.service`, `rpc.method`).

* `job`: keys of `job.duration`: `job.calls|errors|time|max|avg1|avg5|avg15|threads[<system>,<job>]`, `job.discovery` (macros `{#SYSTEM}`, `{#NAME}`); template `zorka_jobs.yaml`.

* `job.last_success.time`: `job.last_success.time.value[<system>,<job>]` (metric `job.last_success.time`) and `job.last_success.time.discovery` (macros `{#SYSTEM}`, `{#NAME}`); template `zorka_jobs.yaml`.

* `job.step.duration`: keys of `job.step.duration`: `job.step.duration.calls|errors|time|max|avg1|avg5|avg15|threads[<job>,<step>]`, `job.step.duration.discovery` (macros `{#JOB_NAME}`, `{#JOB_STEP_NAME}`); template `zorka_jobs.yaml`.

* `job.step.items`: `job.step.items.count[<job>,<step>,<outcome>]` (metric `job.step.items`) and `job.step.items.discovery` (macros `{#JOB_NAME}`, `{#JOB_STEP_NAME}`, `{#JOB_STEP_ITEM_OUTCOME}`); template `zorka_jobs.yaml`.

* `job.schedule.delay`: keys of `job.schedule.delay`: `job.schedule.delay.calls|errors|time|max|avg1|avg5|avg15|threads[<system>,<job>]`, `job.schedule.delay.discovery` (macros `{#SYSTEM}`, `{#NAME}`); template `zorka_jobs.yaml`.

* `job.misfires`: `job.misfires.count[<system>,<job>]` (metric `job.misfires`) and `job.misfires.discovery` (macros `{#SYSTEM}`, `{#NAME}`); template `zorka_jobs.yaml`.

* `db.client`: keys of the metric `db.client.operation.duration`, labels `db.system.name`, `db.namespace`, `db.operation.name`, `db.collection.name`, `server.address` (`db.client.calls|errors|time|max|avg1|avg5|avg15|threads[<system>,<namespace>,<operation>,<collection>,<server>]`, `db.client.discovery` with macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`); empty or missing arguments mean any; template `zorka_db.yaml`.

* `db.client.returned_rows`: keys of `db.client.response.returned_rows` (a counter of rows): `db.client.returned_rows.count[<system>,<namespace>]`, `db.client.returned_rows.discovery`.

* `db.client.connection`: connection pool gauges per `db.client.connection.pool.name`: `db.client.connection.count[<pool>,used|idle]`, `db.client.connection.max[<pool>]`, `db.client.connection.pending_requests[<pool>]`, `db.client.connection.discovery`.

* `db.client.connection.idle`: the idle bounds of a pool: `db.client.connection.idle.max[<pool>]`, `db.client.connection.idle.min[<pool>]`, `db.client.connection.idle.discovery`.

* `db.client.connection.timeouts`: keys of `db.client.connection.timeouts`: `db.client.connection.timeouts.count[<pool>]`, `db.client.connection.timeouts.discovery`.

* `db.client.connection.wait`: keys of `db.client.connection.wait_time`: `db.client.connection.wait.calls|errors|time|max|avg1|avg5|avg15|threads[<pool>]`, `db.client.connection.wait.discovery`.

* `zorka.tag`: keys of `zorka.tag.duration`: `zorka.tag.calls|errors|time|max|avg1|avg5|avg15|threads[<group>,<tag>]`, `zorka.tag.discovery`.

* `http.server`: keys of `http.server.request.duration`: `http.server.calls|errors|time|max|avg1|avg5|avg15|threads[<method>,<route>,<status>]` and `http.server.discovery` (macros `{#METHOD}`, `{#ROUTE}`, `{#STATUS_CODE}`); a request without a route has route `(unmatched)`; missing arguments sum all series.

* `http.server.stream`: keys of `http.server.stream.duration`: `http.server.stream.calls|errors|time|max|avg1|avg5|avg15|threads[<method>,<route>,<close>]` and `http.server.stream.discovery` (macros `{#METHOD}`, `{#ROUTE}`, `{#CLOSE}`); template `zorka_http_server.yaml`.

* `http.server.active_requests`: the key `http.server.active_requests.value`, the number of server requests in progress (metric `http.server.active_requests`).

* `http.client`: keys of `http.client.request.duration`: `http.client.calls|errors|time|max|avg1|avg5|avg15|threads[<method>,<server.address>,<status>]` and `http.client.discovery`.

* `http.client.pool`: HTTP client pool gauges per `http.client.connection.pool.name`: `http.client.pool.open_connections[<pool>,active|idle]` (`http.client.open_connections`, label `http.connection.state`), `http.client.pool.max[<pool>]`, `http.client.pool.pending_requests[<pool>]`, `http.client.pool.count[<pool>]` (`http.client.connection.count`), `http.client.pool.discovery` (macro `{#NAME}`); template `zorka_http_client.yaml`.

* `http.server.request.body.codec`: keys of `http.server.request.body.codec.duration`, without labels: `http.server.request.body.codec.calls|errors|time|max|avg1|avg5|avg15|threads[]`; template `zorka_http_codec.yaml`.

* `http.server.response.body.codec`: the same keys for `http.server.response.body.codec.duration`.

* `http.client.request.body.codec`: the same keys for `http.client.request.body.codec.duration`.

* `jaxrs.server`: the same keys for `jaxrs.server.request.duration` (label method).

* `soap.server`: the same keys for `soap.server.request.duration` (labels `rpc.service`, `rpc.method`).

* `graphql.server`: keys of `graphql.server.request.duration`: `graphql.server.calls|errors|time|max|avg1|avg5|avg15|threads[<type>,<name>]` and `graphql.server.discovery` (macros `{#TYPE}`, `{#NAME}`); template `zorka_graphql.yaml`.

* `integration.route`: keys of the durations of exchanges in Camel routes: `integration.route.calls|errors|time|max|avg1|avg5|avg15|threads[<route>]` and `integration.route.discovery` (macro `{#ROUTE}`); template `zorka_camel.yaml`.

* `integration.handler`: keys of `integration.handler.duration`: `integration.handler.calls|errors|time|max|avg1|avg5|avg15|threads[<endpoint>]` and `integration.handler.discovery` (macro `{#ENDPOINT}`); template `zorka_integration.yaml`.

* `integration.poll`: `integration.poll.count[<endpoint>,empty|messages]` (metric `integration.poll.count`) and `integration.poll.discovery` (macros `{#ENDPOINT}`, `{#RESULT}`); template `zorka_integration.yaml`.

* `integration.gateway`: `integration.gateway.count[<endpoint>]` (metric `integration.gateway.timeouts`) and `integration.gateway.discovery` (macro `{#ENDPOINT}`); template `zorka_integration.yaml`.

* `gateway.route`: keys of `gateway.route.request.duration`: `gateway.route.calls|errors|time|max|avg1|avg5|avg15|threads[<route id>]` and `gateway.route.discovery` (macro `{#ID}`); template `zorka_cloud.yaml`.

* `mail.client`: keys of `mail.client.operation.duration`: `mail.client.calls|errors|time|max|avg1|avg5|avg15|threads[<address>]` and `mail.client.discovery` (macro `{#ADDRESS}`); template `zorka_mail.yaml`.

* `security.authentication`: keys of `security.authentication.duration`: `security.authentication.calls|errors|time|max|avg1|avg5|avg15|threads[<mechanism>]` and `security.authentication.discovery` (macro `{#MECHANISM}`); template `zorka_security.yaml`.

* `security.authorization`: keys of `security.authorization.decisions` (a counter): `security.authorization.count[<decision>]` and `security.authorization.discovery` (macro `{#DECISION}`); template `zorka_security.yaml`.

* `security.token`: keys of `security.token.validation.duration`, as `security.authentication`: `security.token.calls|errors|time|max|avg1|avg5|avg15|threads[<type>]` and `security.token.discovery` (macro `{#TYPE}`); template `zorka_security.yaml`.

* `security.webauthn`: keys of `security.webauthn.registration.duration`: `security.webauthn.calls|errors|time|max|avg1|avg5|avg15|threads[]` and `security.webauthn.discovery` (no macro: the metric has no labels); template `zorka_security.yaml`.

* `gen_ai.client.operation`: keys of `gen_ai.client.operation.duration`, labels `gen_ai.operation.name`, `gen_ai.provider.name`, `gen_ai.request.model`: `gen_ai.client.operation.calls|errors|time|max|avg1|avg5|avg15|threads[<operation>,<provider>,<model>]` and `gen_ai.client.operation.discovery` (macros `{#GEN_AI_OPERATION_NAME}`, `{#GEN_AI_PROVIDER_NAME}`, `{#GEN_AI_REQUEST_MODEL}`); template `zorka_ai.yaml`.

* `gen_ai.client.token`: keys of `gen_ai.client.token.usage` (a counter of tokens), as `gen_ai.client.operation` with `gen_ai.token.type` as the last label: `gen_ai.client.token.count[<operation>,<provider>,<model>,input|output]`, `gen_ai.client.token.discovery` (also macro `{#GEN_AI_TOKEN_TYPE}`); template `zorka_ai.yaml`.

* `websocket.sessions`: the key `websocket.sessions.value`, the number of open WebSocket sessions (metric `websocket.server.active_sessions`); template `zorka_websocket.yaml`.

* `messaging.pulsar.nacked`: keys of `messaging.pulsar.nacked.messages`: `messaging.pulsar.nacked.count[<destination>,<group>]` and `messaging.pulsar.nacked.discovery` (macros `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`); template `zorka_pulsar.yaml`.

* `messaging.pulsar.redelivered`: keys of `messaging.pulsar.redelivered.messages`, as `messaging.pulsar.nacked`: `messaging.pulsar.redelivered.count[<destination>,<group>]`, `messaging.pulsar.redelivered.discovery`.

* `messaging.kafka.failed_attempts`: keys of `messaging.kafka.listener.failed_attempts`: `messaging.kafka.failed_attempts.count[<destination>,<group>]` (summed over `error.type`) and `messaging.kafka.failed_attempts.discovery` (macros `{#MESSAGING_DESTINATION_NAME}`, `{#MESSAGING_CONSUMER_GROUP_NAME}`); template `zorka_kafka.yaml`.

* `messaging.kafka.dlt`: keys of `messaging.kafka.dlt.messages`, as `messaging.kafka.failed_attempts`: `messaging.kafka.dlt.count[<destination>,<group>]`, `messaging.kafka.dlt.discovery`.

* `messaging.rabbitmq.confirms`: keys of `messaging.rabbitmq.confirms`: `messaging.rabbitmq.confirms.count[<operation>]` (`ack`, `nack`) and `messaging.rabbitmq.confirms.discovery` (macro `{#NAME}`); template `zorka_rabbit.yaml`.

* `messaging.rabbitmq.returns`: keys of `messaging.rabbitmq.returns`: `messaging.rabbitmq.returns.count[<destination>]` and `messaging.rabbitmq.returns.discovery` (macro `{#NAME}`); template `zorka_rabbit.yaml`.

* `activemq`: keys that read the ActiveMQ broker itself (`activemq.health`).

* `agent`: keys about the agent itself (`agent.ping`, `agent.version`, `agent.hostname`).

* `jvm`: keys about the JVM (`jvm.memutil`, `jvm.heaputil`, `jvm.fdutil`, `jvm.thread.monitor.avg1|avg5|avg15`).

* `netty.eventloops`: `netty.eventloops.value[<group>]` (metric `netty.eventloop.pending_tasks`) and `netty.eventloops.discovery` (macro `{#GROUP}`).

* `netty.server.connections`: `netty.server.connections.value[<port>]` (metric `netty.server.connection.count`) and `netty.server.connections.discovery` (macro `{#PORT}`).

* `tomcat.threads`: `tomcat.threads.count|busy|limit|queued[<connector>]` (metrics `tomcat.thread.*`) and `tomcat.threads.discovery` (macro `{#NAME}`); template `zorka_http_server.yaml`.

* `tomcat.connections`: `tomcat.connections.count|limit[<connector>]` (metrics `tomcat.connection.*`) and `tomcat.connections.discovery` (macro `{#NAME}`); template `zorka_http_server.yaml`.

* `jetty.threads`: `jetty.threads.count|busy|idle|limit|queued[<server>]` (metrics `jetty.thread.*`) and `jetty.threads.discovery` (macro `{#NAME}`); template `zorka_http_server.yaml`.

* `jetty.connections`: `jetty.connections.count[<connector>]` (metric `jetty.connection.count`) and `jetty.connections.discovery` (macro `{#NAME}`); template `zorka_http_server.yaml`.

* `undertow.threads`: `undertow.threads.count|busy|limit|queued[<worker>]` (metrics `undertow.thread.*`) and `undertow.threads.discovery` (macro `{#NAME}`); template `zorka_http_server.yaml`.

* `undertow.connections`: `undertow.connections.count|limit[<listener>]` (metrics `undertow.connection.*`) and `undertow.connections.discovery` (macro `{#NAME}`); template `zorka_http_server.yaml`.

* `tls.expiry`: `tls.expiry.value[<bundle>]` (metric `tls.certificate.expiry`) and `tls.expiry.discovery` (macro `{#NAME}`); template `zorka_tls.yaml`.

* `executor`: `executor.<stat>[<executor>]` with the statistics `active`, `size`, `max`, `queue` and `completed` (metrics `executor.active`, `executor.pool.size`, `executor.pool.max`, `executor.queue`, `executor.completed`) and `executor.discovery` (macro `{#NAME}`); template `zorka_async.yaml`.

* `executor.rejected`: `executor.rejected.count[<executor>]` (metric `executor.rejected`) and `executor.rejected.discovery` (macro `{#NAME}`); template `zorka_async.yaml`.

* `cache.requests`: `cache.requests.count[<name>,<result>]` (metric `cache.requests`) and `cache.requests.discovery` (macros `{#NAME}`, `{#RESULT}`); template `zorka_cache.yaml`.

* `cache.operations`: `cache.operations.count[<name>,<operation>]` (metric `cache.operations`) and `cache.operations.discovery` (macros `{#CACHE_NAME}`, `{#CACHE_OPERATION_NAME}`); template `zorka_cache.yaml`.

* `hibernate.flush`: keys of `hibernate.flush.duration`: `hibernate.flush.calls|errors|time|max|avg1|avg5|avg15|threads[<unit>]` and `hibernate.flush.discovery` (macro `{#NAME}`); template `zorka_jpa.yaml`.

* `jpa.lock.failures`: `jpa.lock.failures.count[<kind>]` (metric `jpa.lock.failures`) and `jpa.lock.failures.discovery` (macro `{#FAILURE_KIND}`); template `zorka_jpa.yaml`.

* `mybatis.statement`: keys of `mybatis.statement.duration`, label `mybatis.statement.id`: `mybatis.statement.calls|errors|time|max|avg1|avg5|avg15|threads[<id>]`, `mybatis.statement.discovery` with macro `{#ID}`; empty or missing arguments mean any; template `zorka_mybatis.yaml`.

* `spring.tx.completion`: keys of `spring.tx.completion.duration`: `spring.tx.completion.calls|errors|time|max|avg1|avg5|avg15|threads[<outcome>]` and `spring.tx.completion.discovery` (macro `{#OUTCOME}`); template `zorka_spring_tx.yaml`.

* `logging.events`: `logging.events.count[<level>]` (metric `logging.events`; `logging.events.count[]` counts all levels) and `logging.events.discovery` (macro `{#LEVEL}`, not used by the template); template `zorka_logging.yaml`, with one static item per level.

* `retry.calls`: `retry.calls.count[<system>,<name>,<outcome>]` (metric `retry.calls`) and `retry.calls.discovery` (macros `{#SYSTEM}`, `{#NAME}`, `{#OUTCOME}`); template `zorka_resilience.yaml`.

* `retry.attempts`: `retry.attempts.count[<system>,<name>]` (metric `retry.attempts`) and `retry.attempts.discovery` (macros `{#SYSTEM}`, `{#NAME}`); template `zorka_resilience.yaml`.

* `spring.application.started.time`: `spring.application.started.time.value` (metric `spring.application.started.time`); template `zorka_spring_lifecycle.yaml`.

* `spring.application.ready.time`: `spring.application.ready.time.value` (metric `spring.application.ready.time`); template `zorka_spring_lifecycle.yaml`.

* `spring.application.ready`: `spring.application.ready.value` (metric `spring.application.ready`); template `zorka_spring_lifecycle.yaml`.

* `spring.application.availability`: `spring.application.availability.value[<type>]` (metric `spring.application.availability`) and `spring.application.availability.discovery` (macro `{#TYPE}`); template `zorka_spring_lifecycle.yaml`.

* `spring.health.status`: `spring.health.status.value[<contributor>]` (metric `spring.health.status`) and `spring.health.status.discovery` (macro `{#CONTRIBUTOR}`); template `zorka_spring_lifecycle.yaml`.

* `spring.health.check.duration`: keys of `spring.health.check.duration`: `spring.health.check.duration.calls|errors|time|max|avg1|avg5|avg15|threads[<contributor>]` and `spring.health.check.duration.discovery` (macro `{#CONTRIBUTOR}`); template `zorka_spring_lifecycle.yaml`.

* `spring.data.repository`: keys of `spring.data.repository.invocation.duration`: `spring.data.repository.calls|errors|time|max|avg1|avg5|avg15|threads[<repository>,<method>]` and `spring.data.repository.discovery` (macros `{#NAME}`, `{#METHOD}`); template `zorka_spring_data.yaml`.

* `spring.data.repository.reactive`: keys of `spring.data.repository.reactive.invocations` (a counter): `spring.data.repository.reactive.count[<repository>,<method>]` and `spring.data.repository.reactive.discovery` (macros `{#NAME}`, `{#METHOD}`); template `zorka_spring_data.yaml`.

* `spring.data.aggregate`: keys of `spring.data.aggregate.operation.duration`: `spring.data.aggregate.calls|errors|time|max|avg1|avg5|avg15|threads[<entity>,<operation>]` and `spring.data.aggregate.discovery` (macros `{#NAME}`, `{#OPERATION}`); template `zorka_spring_data.yaml`.

* `breaker.calls`: `breaker.calls.count[<system>,<name>,<outcome>]` (metric `breaker.calls`) and `breaker.calls.discovery` (macros `{#SYSTEM}`, `{#NAME}`, `{#OUTCOME}`); template `zorka_resilience.yaml`.

* `breaker.transitions`: `breaker.transitions.count[<system>,<name>,<state>]` (metric `breaker.transitions`) and `breaker.transitions.discovery` (macros `{#SYSTEM}`, `{#NAME}`, `{#STATE}`); template `zorka_resilience.yaml`.

* `breaker`: `breaker.state[<name>]` (metric `breaker.state`) and `breaker.discovery` (macro `{#NAME}`); template `zorka_resilience.yaml`.

* `concurrency_limit`: `concurrency_limit.in_progress[<name>]` (metric `concurrency_limit.in_progress`) and `concurrency_limit.discovery` (macro `{#NAME}`); template `zorka_resilience.yaml`.

* `concurrency_limit.wait.duration`: keys of `concurrency_limit.wait.duration`: `concurrency_limit.wait.duration.calls|errors|time|max|avg1|avg5|avg15|threads[<name>]` and `concurrency_limit.wait.duration.discovery` (macro `{#NAME}`); template `zorka_resilience.yaml`.

* `concurrency_limit.calls`: `concurrency_limit.calls.count[<name>,<outcome>]` (metric `concurrency_limit.calls`) and `concurrency_limit.calls.discovery` (macros `{#NAME}`, `{#OUTCOME}`); template `zorka_resilience.yaml`.

* `bulkhead`: `bulkhead.available_permits[<name>]` (metric `bulkhead.available_permits`) and `bulkhead.discovery` (macro `{#NAME}`); template `zorka_resilience.yaml`.

* `bulkhead.calls`: `bulkhead.calls.count[<name>,<outcome>]` (metric `bulkhead.calls`) and `bulkhead.calls.discovery` (macros `{#NAME}`, `{#OUTCOME}`); template `zorka_resilience.yaml`.

* `ratelimiter`: `ratelimiter.available_permits[<name>]` (metric `ratelimiter.available_permits`) and `ratelimiter.discovery` (macro `{#NAME}`); template `zorka_resilience.yaml`.

* `ratelimiter.calls`: `ratelimiter.calls.count[<name>,<outcome>]` (metric `ratelimiter.calls`) and `ratelimiter.calls.discovery` (macros `{#NAME}`, `{#OUTCOME}`); template `zorka_resilience.yaml`.

## Trace Types

A Trace Type is the category of a Span; the technology is an attribute (`db.system.name`, `messaging.system`,
`rpc.system`, `job.system`, `breaker.system`). Modules use the constants of `TraceTypes`. A Span that has none of the
attributes its type is shown by, as listed below, is shown by its `app.operation`, if it has one.

* `http`: an incoming or outgoing HTTP exchange; shown by `url.path`, else `url.full`.

* `db`: a database call; shown by `db.query.text`, else `db.operation.name`, else `code.function.name`.

* `messaging`: sending or receiving a message; shown by `messaging.destination.name`, else `messaging.operation.name`.

* `rpc`: a remote procedure call; shown by `rpc.method`, else `rpc.service`.

* `graphql`: a GraphQL operation; shown by `graphql.operation.name`, else `graphql.operation.type`.

* `websocket`: an inbound WebSocket message or STOMP dispatch; shown by `url.path`, else `messaging.destination.name`.

* `job`: a scheduled or batch job, or a step of one; shown by `job.step.name`, else `job.name`.

* `async`: work that finishes on another thread; shown by `code.function.name`.

* `integration`: an integration endpoint or route; shown by `integration.endpoint`, else `integration.route`.

* `mail`: a mail operation; shown by `mail.operation`.

* `startup`: application startup; shown by `service.name`.

* `spring`: framework-internal work of Spring; shown by `code.function.name`.

* `breaker`: a circuit breaker, retry or concurrency limit; shown by `breaker.name`.

* `app`: business code of the application; shown by `app.operation`, else `code.function.name`.
