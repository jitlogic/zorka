---
layout: docs
title: "Probe Group elasticsearch"
short: "elasticsearch"
comment: "Elasticsearch Java client, low-level REST clients and Spring Data Elasticsearch"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 18
---

The Probe Group `elasticsearch` traces and counts Elasticsearch requests of the Java API client (`elasticsearch-java`),
of the low-level REST clients used alone and, through them, of Spring Data Elasticsearch: every request is one `db`
Span with its endpoint, index and status. Module `db/elasticsearch` registers it; its Module Triggers are
`co.elastic.clients`, `org.elasticsearch.client` and `org.springframework.data.elasticsearch`, so it is created when the
application loads one of these libraries (or list it in `modules`).

## Key and default

- Key `elasticsearch.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `elasticsearch.instrument = no` no Elasticsearch Probe is registered. No data options and no obsolete keys.
- The Probes need the tracer: with `tracer = no` none is registered, so there is no Span and no `db.client.operation.duration` record (one information line says so).
- With `tracer.distributed = yes` the Spans are marked as client Spans (`span.kind`); no trace header is written.

## Libraries and Boot lines

- Library elasticsearch-java (`co.elastic.clients:elasticsearch-java`) 8.5 to 9.5, synchronous and asynchronous clients.
- Library `org.elasticsearch.client:elasticsearch-rest-client` (the low-level client of elasticsearch-java 8.x, also used alone) and `co.elastic.clients:elasticsearch-rest5-client` (that of 9.x).
- Library Spring Data Elasticsearch (`org.springframework.data:spring-data-elasticsearch`) 5.0 to 6.2: the imperative `ElasticsearchOperations` (`ElasticsearchTemplate`) and the repositories over it.
- Boot lines 3.0 to 3.5 use `elasticsearch-rest-client` with elasticsearch-java 8.x, Boot lines 4.0 to 4.2 `elasticsearch-rest5-client` with 9.x. The e2e stack is the `data-nosql` app `elasticsearch`, against Elasticsearch 8 and 9 servers.

## Probes

- Probe `ES_OP`: hooks `performRequest` of every `co.elastic.clients.transport.Transport`; opens the `db` Span of a synchronous call of the Java client and records its metric.
- Probe `ES_OP_ASYNC`: hooks `performRequestAsync` of the same interface; opens no Span, it only tells `ES_LL_ASYNC` the endpoint and the bulk size.
- Probe `ES_LL`: hooks `performRequest(Request)` of `org.elasticsearch.client.RestClient` and of `co.elastic.clients.transport.rest5_client.low_level.Rest5Client`; under `ES_OP` it notes the request and response facts, alone it opens a `db` Span named by the HTTP method.
- Probe `ES_LL_ASYNC`: hooks `performRequestAsync(Request, ResponseListener)` of both low-level clients; begins the Async Span of the request.
- Probe `ES_LL_DONE`: hooks `onSuccess` and `onFailure` of every `ResponseListener` of both low-level clients; ends the Async Span of that listener and records its metric, once.
- Probe `ES_RETRY`: hooks the private `performRequestAsync` of both low-level clients, through which every attempt goes, so a retry on an I/O thread opens no `http` Span.
- Probe `ES_SPRING_DATA`: hooks `save`, `get`, `multiGet`, `exists`, `delete`, `update`, `bulkIndex`, `bulkUpdate`, `search`, `searchForStream`, `multiSearch`, `count`, `index`, `reindex` and `updateByQuery` of every `org.springframework.data.elasticsearch.core.ElasticsearchOperations`; the outermost method name becomes an attribute of the Spans made inside.
- No Probe wraps a listener, a future or any other object of the application, and no argument or result is replaced.

## No duplicate HTTP Span

- An Elasticsearch `db` Span stands for the HTTP request: the Apache HTTP client beneath (Module `apache/httpclient`) opens no `http` Span for it, also on a retry on an I/O thread, and records no `http.client.request.duration`.
- Requests to Elasticsearch therefore carry no `traceparent` header and are not counted in the `http.client.*` metrics.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `elasticsearch`). Names are described in `install/common/names.md`.
- Attribute `db.operation.name`: the endpoint id of the Java client without its `es/` prefix (`index`, `get`, `search`, `bulk`, `indices.create`, …); the HTTP method of a request of a low-level client used alone.
- Attribute `http.request.method`: the HTTP method of the request.
- Attribute `db.collection.name`: the first segment of the request path when it does not start with `_` (the index or the list of indices). Later path segments, such as document ids, are never recorded.
- Attributes `server.address` and `server.port`: the node that answered.
- Attribute `db.namespace`: the cluster name of the response header `X-Found-Handling-Cluster`, which Elastic Cloud sends; absent otherwise.
- Attribute `db.response.status_code`: the HTTP status of the response.
- Attribute `db.operation.batch.size`: the number of operations of a `bulk` call of the Java client, when 2 or more.
- Attribute `elasticsearch.bulk.failed_items`: the number of items with an error in the response of a synchronous `bulk` call, when above 0.
- Attribute `spring.data.operation`: the Spring Data Elasticsearch template method (`save`, `search`, …) the request was made in.
- Attribute `error.type` on a failed request: the status as text when it is 400 or more, else the class name of the exception.
- Never recorded: `db.query.text`, `url.full`, request parameters, headers other than the cluster name, request and response bodies (search bodies, documents, ids).
- The messages of the exceptions of the Java client and of the low-level clients are not recorded (they can hold paths with document ids and response bodies); class names and stack traces are. This also covers their exceptions wrapped by Spring Data.

## Metrics

- Metric `db.client.operation.duration` (seconds, one per request; shared with the Probe Group `jdbc`): Prometheus `db_client_operation_duration_seconds` (`_count`, `_sum`, `_bucket`) with labels `db_system_name` (`elasticsearch`), `db_namespace`, `db_operation_name`, `db_collection_name`, `server_address` and `error_type`; the metric's labels are `db.system.name`, `db.namespace`, `db.operation.name`, `db.collection.name`, `server.address`, in this order.
- Zabbix keys `db.client.calls[elasticsearch,{namespace},{operation},{collection},{server}]`, `db.client.errors`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15`, `db.client.threads` with the same arguments, and `db.client.discovery[]`; empty or missing arguments mean any: `db.client.calls[elasticsearch]` counts every request, `db.client.calls[elasticsearch,,search]` the searches. `db.client.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client`, shared by every database Module.

## Limits

- A status of 400 or more always sets `error.type` and counts as an error of the metric (except in a synchronous call under `RetryConfig`, below), also when the application expects it: reading a missing document (404) counts as an error. A synchronous call also marks its Span as failed, without by itself making the trace be submitted when the call returns normally.
- The Span of an asynchronous call is marked as failed only when the call ends with an exception (`onFailure`); with a status of 400 or more passed to `onSuccess` it carries `error.type` only.
- Asynchronous `bulk` responses are decoded after the Span ended: no `elasticsearch.bulk.failed_items`.
- No `url.full` and no query text.
- With the retry configuration of elasticsearch-java 9.5 (`RetryConfig`), a synchronous call is one `db` Span; attempts that the client's scheduler starts later get `db` Spans of their own, named by the HTTP method. Nothing reads the response of the call itself: its Span and record have no `server.address`, `server.port` or `db.namespace`, and they have a status and `error.type` only from an exception the call throws. A 404 that returns normally, for a missing document, is then not counted as an error.
- A low-level client that cannot start an asynchronous request calls `onFailure` on the caller's thread, from inside `performRequestAsync`. What the application sends from that callback is taken as part of the failed request: an HTTP request gets no `http` Span, no `traceparent` header and no `http.client` record, and an Elasticsearch request sent again through a low-level client gets no Span and no record.
- A `ResponseListener` object passed to a second request while the first is still running gives one Span, for the first one.
- The reactive Spring Data Elasticsearch operations set no `spring.data.operation`; their requests are traced by the low-level Probes.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
