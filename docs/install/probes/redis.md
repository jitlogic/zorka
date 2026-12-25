---
layout: docs
title: "Probe Group redis"
short: "redis"
comment: "Lettuce and Jedis commands, Spring Data Redis pipelines and listeners, Jedis pools"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 17
---

The Probe Group `redis` (Module `db/redis`) traces and counts the commands of the Redis clients Lettuce and Jedis: one
`db` Span and one call of the metric `db.client.operation.duration` per command or pipeline, and gauges, wait times and
timeouts of Jedis pools. Everything built on the two clients, such as Spring Data Redis, is covered through them. The
Module Triggers are `io.lettuce.core`, `redis.clients.jedis` and `org.springframework.data.redis`, so the Module is
created when the application loads one of them (or list it in `modules`).

A Lettuce command completes on the client's own thread, so its Span is an Async Span: a child of the Span that was
current when the command was handed to the connection, ended when the client has the reply or the error. The Span of a
Jedis command is an ordinary synchronous one.

Each message that a listener container of Spring Data Redis delivers to a pub/sub `MessageListener` or to a stream
`StreamListener` is one more `db` Span, on the listener's thread: a Root Span there, with the Redis commands of the
listener as its children. The Probes only observe: they change no message, listener, subscription or acknowledgement
and send no command.

## Key and default

- Key `redis.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `redis.instrument = no` no Probe of the group is registered and its metrics are not exported.
- No data options: keys, values, arguments, channel names and replies are never read, and `sql.params` does not apply. No obsolete keys.
- With `tracer = no` the Lettuce Probes are not registered (the duration of a Lettuce command is that of its Span; one line in the log says so). The listener Probes are not registered either. The metrics of Jedis commands, of pipelines and of pools stay.

## Libraries and Boot lines

- Lettuce (`io.lettuce:lettuce-core`) 6.2.7 to 7.8.0, managed on Boot 3.0 to 4.2.
- Jedis (`redis.clients:jedis`) 4.3.2 to 8.0.2.
- Spring Data Redis (`org.springframework.data:spring-data-redis`) 3.0 to 4.2, over either client.
- There is no `javax` or `jakarta` type in the hooks.

## Probes

- Probe `LETTUCE_CONNECT`: hooks the private `io.lettuce.core.RedisClient#connectStatefulAsync`; keeps the host and port of the connection.
- Probes `LETTUCE_DISPATCH` and `LETTUCE_DISPATCH_ALL`: hook `io.lettuce.core.RedisChannelHandler#dispatch` of one command and of a collection, and the same methods of its subclasses; begin one Span per command. Only the outermost call counts (re-entry guard `redis`). The sync, async and reactive APIs, Pub/Sub connections and the `LettuceConnection` of Spring Data Redis all go through them.
- Probes `LETTUCE_COMPLETE` and `LETTUCE_COMPLETE_ERROR`: hook `complete`, `cancel` and `completeExceptionally` of every `io.lettuce.core.protocol.RedisCommand`; end the Span and count the command, with the error reply or the client's exception. Only the first end of a command counts.
- Probe `LETTUCE_CANCEL_REACTIVE`: hooks `cancel` of `io.lettuce.core.RedisPublisher$RedisSubscription`, the subscription of the reactive API; ends the Span and counts the command, because this cancel does not reach the command the Span belongs to.
- Probe `JEDIS_COMMAND`: hooks the public `redis.clients.jedis.Connection#executeCommand`, through which `Jedis`, `UnifiedJedis`, `JedisPooled` and `RedisClient` send their commands.
- Probe `JEDIS_DIRECT`: hooks the methods of `redis.clients.jedis.Jedis` that send by themselves: `ping`, `select`, `publish`, `watch`, `unwatch`, `flushDB`, `flushAll`, `dbSize`, `info` and `echo`.
- Probe `JEDIS_TX`: hooks `exec` and `discard` of `redis.clients.jedis.Transaction` and `TransactionBase`: one Span for the transaction.
- Probe `JEDIS_PIPELINE`: hooks `sync` and `syncAndReturnAll` of `redis.clients.jedis.Pipeline`: one `BATCH` Span for the queued commands; an empty pipeline gives none.
- Probe `DATA_REDIS_PIPELINE`: hooks the public `executePipelined` methods of `org.springframework.data.redis.core.RedisTemplate`: one `BATCH` Span, only for the outermost pipeline of a thread (re-entry guard `redis.pipeline`, shared with `JEDIS_PIPELINE`).
- Probe `REDIS_PUBSUB_LISTENER`: hooks `org.springframework.data.redis.listener.RedisMessageListenerContainer#processMessage`: one Span per message and listener. Only the outermost listener call of a thread counts (re-entry guard `redis.listener`, shared with `REDIS_STREAM_LISTENER`).
- Probe `REDIS_STREAM_LISTENER`: hooks `onMessage` of every class that implements `org.springframework.data.redis.stream.StreamListener`: one Span per record.
- Probe `REDIS_PUBSUB_ERROR`: hooks `handleListenerException` of `RedisMessageListenerContainer` and of `org.springframework.data.redis.listener.adapter.MessageListenerAdapter`, where Spring handles the errors of pub/sub listeners; marks the open listener Span as an error and begins none.
- Probe `JEDIS_POOL`: hooks the constructors of `redis.clients.jedis.util.Pool`; tracks the pool in the pool gauges.
- Probe `JEDIS_BORROW`: hooks `redis.clients.jedis.util.Pool#getResource`; records the wait time of the borrow and whether it timed out.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `redis`); `span.kind` `CLIENT`, for a listener Span `CONSUMER`, with `tracer.distributed = yes`; the agent attributes (`agent.attrs.*`, e.g. `local.service`). Names are described in `install/common/names.md`.
- Attribute `db.operation.name`: the command as sent, in upper case (`GET`, `FT.SEARCH`); `BATCH` for a pipeline, `other` when it is not known. For a listener Span `pubsub.message` (channel and pattern subscriptions) or `stream.message` (stream record).
- Attribute `code.function.name`, on listener Spans: the class and method that handle the message, `<listener class>.onMessage`; for a `MessageListenerAdapter` the class and method of its delegate, for an `@RedisListener` method the bean class and the method. A pub/sub listener given as a lambda is named by the class that holds it.
- Attribute `db.operation.batch.size`: the number of commands of a pipeline of two or more.
- Attribute `db.namespace`: the database index of a Lettuce connection. Never set for Jedis and for Lettuce master/replica connections (`readFrom` in Spring Data Redis). Not set for a command sent on the Lettuce cluster connection itself, but set for a command that runs on a connection to a single node of the cluster, `0` for database 0 (see Limits).
- Attributes `server.address` and `server.port`: the server the connection was made to; absent for Lettuce cluster connections, for Lettuce master/replica connections (`readFrom` in Spring Data Redis) and connections made through Sentinel, for a Jedis socket factory of the application and on the pipeline Span of Spring Data Redis.
- Attribute `error.type`: the class name of the exception, on a failed command or listener call; for the error of an adapter's delegate the class of the exception the delegate threw.
- Attribute `db.response.status_code`: the first word of an error reply, such as `ERR`, `WRONGTYPE` or `NOSCRIPT`.
- Attribute `db.query.text` is never set: a Redis command line carries keys and values.
- The messages of `RedisCommandExecutionException` (Lettuce) and `JedisDataException` (Jedis), their subclasses and the exceptions that wrap them are left out of every trace, also with `redis.instrument = no`, because an error reply repeats arguments of the command. Class, stack and status code stay.
- The message of Spring's `RedisListenerExecutionFailedException` is left out in the same way, because it can hold the payload and the channel.
- Channel names, patterns, stream keys, record ids, message bodies and record fields are never read.

## Metrics

- The listener Probes have no metric.
- Metric `db.client.operation.duration` (seconds, per command or pipeline; shared with the other database groups): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`redis`), `db_namespace` (Lettuce), `db_operation_name`, `server_address` and `error_type` for failed commands.
- Its Zabbix keys: `db.client.calls[redis,{namespace},{operation},,{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15` and `db.client.threads` with the same arguments, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; missing trailing arguments mean any, for example `db.client.calls[redis]`. `db.client.threads` is not measured for this group and reads 0.
- Jedis pools are named by the `name` of their JMX registration (`pool`, `pool1`, …), or `jedis-{n}` in the order of construction when they have none. The names of at most 1,000 live pools are kept; a further pool without a JMX name is `jedis-other`, one name for all of them (the pools of the group [jdbc.pool](jdbc.pool.md) get no name there). The name is the label `db_client_connection_pool_name` and the LLD macro `{#NAME}`.
- Metric `db.client.connection.count` with `db.client.connection.state` = `used` or `idle`: Prometheus `db_client_connection_count`; Zabbix keys `db.client.connection.count[{name},used]` and `db.client.connection.count[{name},idle]`.
- Metrics `db.client.connection.max` and `db.client.connection.pending_requests`: Prometheus `db_client_connection_max` and `db_client_connection_pending_requests`; Zabbix keys `db.client.connection.max[{name}]` and `db.client.connection.pending_requests[{name}]`, discovery `db.client.connection.discovery[]`.
- Metrics `db.client.connection.idle.max` and `db.client.connection.idle.min`: Prometheus `db_client_connection_idle_max` and `db_client_connection_idle_min`; Zabbix keys `db.client.connection.idle.max[{name}]` and `db.client.connection.idle.min[{name}]`, discovery `db.client.connection.idle.discovery[]`.
- Metric `db.client.connection.wait_time` (seconds, one call per borrow, failed ones included): Prometheus `db_client_connection_wait_time_seconds` with `error_type` for failed borrows; Zabbix keys `db.client.connection.wait.calls[{name}]`, `.errors`, `.time`, `.max`, `.avg1`, `.avg5`, `.avg15` and `.threads` with the same argument, discovery `db.client.connection.wait.discovery[]`. `.threads` is not measured and reads 0.
- Metric `db.client.connection.timeouts` (borrows that found no free connection in time): Prometheus `db_client_connection_timeouts_total`; Zabbix key `db.client.connection.timeouts.count[{name}]`, discovery `db.client.connection.timeouts.discovery[]`. The series appears with the first timeout.
- When a pool is garbage collected its gauges go; wait time and timeouts are cumulative and stay.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the families `db.client`, `db.client.connection`, `db.client.connection.idle`, `db.client.connection.timeouts` and `db.client.connection.wait`. The group has no template of its own.

## Limits

- Jedis methods that send by themselves and are not listed for `JEDIS_DIRECT` have no Span: `subscribe` and the server administration commands (ACL, client, cluster, config, memory, module, object, script, sentinel, server and slowlog).
- No Span for the pipelines of Jedis cluster and sharded clients (`MultiNodePipelineBase`) and for a value served from a client-side cache.
- A queued command of a Jedis pipeline or transaction has no Span of its own: the pipeline, `EXEC` or `DISCARD` is one Span. Under Lettuce every queued command is a Span.
- No `db.namespace` for Jedis: a connection does not keep its database index.
- Lettuce cluster connections have neither `server.address` nor `db.namespace`. A connection to a single node of the cluster has no `server.address` either, but it has the `db.namespace` it runs in, `0` for database 0: a connection from `getConnection(nodeId)`, and the node connections on which Lettuce itself sends the commands of a call on the cluster connection, such as `KEYS`, `DBSIZE` and `SCAN`. Master/replica and Sentinel connections have no `server.address` and `server.port`. A data connection that `RedisClient` makes through Sentinel keeps the `db.namespace` of its URI. A master/replica connection (`MasterReplica`, `readFrom` in Spring Data Redis) has no `db.namespace`, in Spans and metrics, also with Sentinel and after a `SELECT`, because each of its nodes has a connection, and a database, of its own. The pipeline Span of Spring Data Redis has no `server.address`.
- Lettuce commands beyond `tracer.async.max` open ones, as in a very wide pipeline, are neither traced nor counted. A command without reply for `tracer.async.timeout` loses its Span.
- A Lettuce command that is cancelled is counted without `error.type`, also a sync call that times out (the client cancels its command) and a reactive command that is timed out or cancelled by its subscriber (also by an operator such as `take(1)`); its Span ends at the cancel.
- A Lettuce command that a reactive error handler (a fallback, `retry()`) sends while the client is still refusing another one in the same call (connection closed, request queue full, disconnected with commands rejected) is neither traced nor counted.
- A Jedis pool that checks its idle connections makes a `PING` Span for each check.
- A stream listener given as a lambda or a method reference has no Span: the JVM does not let an agent instrument its class.
- No listener Span for the reactive `StreamReceiver` and `ReactiveRedisMessageListenerContainer`, nor for the pub/sub listeners of Lettuce and Jedis themselves (`RedisPubSubListener`, `JedisPubSub`).
- A listener Span does not tell a pattern subscription from a channel subscription.
- A listener Span has no link to the publisher: Redis messages carry no headers.
- An error of an `@RedisListener` method (Boot 4.1 and later) does not mark its Span: Spring logs it in place.
- An error does not mark the Span when a subclass of the container (`RedisMessageListenerContainer`) or of `MessageListenerAdapter` overrides `handleListenerException` without calling `super`.
- Only Jedis pools have pool metrics, not the commons-pool2 pool of Lettuce connections.
- Two live Jedis pools of one name share the series of wait time and timeouts; the gauges of the second are named `<name>#2`. So a pool made anew under the JMX name of a closed one has `#2` gauges until the old one is garbage collected.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
