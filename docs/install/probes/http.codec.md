---
layout: docs
title: "Probe Group http.codec"
short: "http.codec"
comment: "request and response bodies in Spring MVC message converters and WebFlux and WebClient codecs"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 35
---

The Probe Group `http.codec` measures how long an application spends turning HTTP bodies into objects and back. It adds
the codec time, size and media type of request and response bodies to the `http` Span the body belongs to: the server
Span of a Spring MVC or WebFlux request, or the client Span of a `WebClient` call. Three metrics count the same calls.
Module `http/spring-codec` registers it; its Module Triggers are
`org.springframework.web.servlet.mvc.method.annotation`, `org.springframework.http.codec` and
`org.springframework.core.codec`. The Spans themselves belong to the Probe Groups [http.server](http.server.md) and
[http.client](http.client.md). Jackson 2 and Jackson 3 are both covered.

## Key and default

- Key `http.codec.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `http.codec.instrument = no` no Probe of the group is registered and its three metrics are not exported to Prometheus or Zabbix. The group has no options and no obsolete keys of its own.
- `http.stats = no` switches the three metrics off, as it does for all HTTP metrics; the attributes stay. The attributes follow the tracing of the request (`http.trace` and `http.trace.time`); a request that is not traced still feeds the metrics.
- `tracer.async.max` and `tracer.async.timeout` bound the table that links WebFlux and WebClient codec calls to their message; entries of ended requests make room for new ones (while nearly all requests are still open, a full table is checked for ended ones only every 50 ms); bodies that do not fit are not recorded and count in the agent statistic `AsyncOverflow`.

## Libraries and Boot lines

- Library `spring-webmvc` 6.0 to 7.1 (the converter call sites), `spring-web` 6.0 to 7.1 (the reactive reader, writer and Jackson codecs), `spring-core` 6.0 to 7.1 (`Decoder` and `Hints`) and `spring-webflux` 6.0 to 7.1. The hooked classes have no `javax` or `jakarta` package in their names, so one Probe serves every version.
- Boot lines 3.0 to 4.2: managed. The Jackson 3 encoder (`tools.jackson`) exists only from Framework 7 on (Boot 4.0 to 4.2); the Jackson 2 encoder exists on every line.

## Probes

- Probe `CODEC_MVC_READ`: hooks `org.springframework.web.servlet.mvc.method.annotation.AbstractMessageConverterMethodArgumentResolver#readWithMessageConverters(HttpInputMessage, MethodParameter, Type)`; records the reading of a `@RequestBody` or `HttpEntity` argument, whichever converter reads it: the duration, the media type and the `Content-Length` of the request.
- Probe `CODEC_MVC_WRITE`: hooks `org.springframework.web.servlet.mvc.method.annotation.AbstractMessageConverterMethodProcessor#writeWithMessageConverters(T, MethodParameter, ServletServerHttpRequest, ServletServerHttpResponse)`; records the writing of a `@ResponseBody` or `ResponseEntity`: the duration and, as they are after the call, the media type and `Content-Length` of the response.
- Probe `CODEC_WRITE`: hooks `org.springframework.http.codec.EncoderHttpMessageWriter#write`; links the hints map of the write to its message (a server response or a client request). It records nothing itself.
- Probes `CODEC_READ` and `CODEC_DECODE_RELAY`: hook `org.springframework.http.codec.DecoderHttpMessageReader#read` and `#readMono`, and `decode` and `decodeToMono` (the forms that take a `Publisher`) of every `org.springframework.core.codec.Decoder`; link the hints map of the decoder to the server request being read. They record nothing themselves.
- Probe `CODEC_HINTS`: hooks `org.springframework.core.codec.Hints#merge`; a copy the codecs make of a linked hints map is linked too.
- Probe `CODEC_DECODE_VALUE`: hooks `decode(DataBuffer, ResolvableType, MimeType, Map)` of every `org.springframework.core.codec.Decoder`; records the duration and the readable bytes of the buffer.
- Probe `CODEC_ENCODE_VALUE`: hooks `encodeValue` and `encodeStreamingValue` of `org.springframework.http.codec.json.AbstractJackson2Encoder`; records the duration and the bytes of the returned buffer. Probe `CODEC_ENCODE_VALUE_J3` does the same for the Jackson 3 encoder `org.springframework.http.codec.AbstractJacksonEncoder`.
- No body, value, publisher or buffer is wrapped, replaced or read by the Probes.

## Trace Types and attributes

- No Span of its own; the attributes go to the Span of Trace Type `http` (technology attribute `span.kind`) that the body belongs to. "Request" and "response" name the HTTP message on both sides: a server reads its request body, a `WebClient` writes it.
- Attributes `http.request.body.media_type` and `http.response.body.media_type` (`type/subtype`, without parameters), `http.request.body.codec_duration` and `http.response.body.codec_duration` (seconds), `http.request.body.size` and `http.response.body.size` (bytes). A reactive body made by several codec calls, such as a `Flux` written as a JSON array, has the sums of its calls.
- Sizes: on Spring MVC the `Content-Length`, so a response body written without one, as the Jackson converters do, has no size; on WebFlux and `WebClient` the bytes the codec read or wrote, before any compression.
- A failing call, for example malformed JSON, still records its duration. The group sets no `error.type` on the Span. Names are described in `install/common/names.md`.

## Metrics

- Metric `http.server.request.body.codec.duration` (seconds, one observation per codec call that read a server request body): Prometheus `http_server_request_body_codec_duration_seconds`; Zabbix keys `http.server.request.body.codec.calls[]`, `http.server.request.body.codec.errors`, `http.server.request.body.codec.time`, `http.server.request.body.codec.max`, `http.server.request.body.codec.avg1`, `http.server.request.body.codec.avg5`, `http.server.request.body.codec.avg15` and `http.server.request.body.codec.threads`. `http.server.request.body.codec.threads` is not measured for this group and reads 0.
- Metric `http.server.response.body.codec.duration` (the same for writing a server response body): Prometheus `http_server_response_body_codec_duration_seconds`; Zabbix keys `http.server.response.body.codec.calls[]`, `http.server.response.body.codec.errors`, `http.server.response.body.codec.time`, `http.server.response.body.codec.max`, `http.server.response.body.codec.avg1`, `http.server.response.body.codec.avg5`, `http.server.response.body.codec.avg15` and `http.server.response.body.codec.threads`. `http.server.response.body.codec.threads` is not measured for this group and reads 0.
- Metric `http.client.request.body.codec.duration` (the same for writing a `WebClient` request body): Prometheus `http_client_request_body_codec_duration_seconds`; Zabbix keys `http.client.request.body.codec.calls[]`, `http.client.request.body.codec.errors`, `http.client.request.body.codec.time`, `http.client.request.body.codec.max`, `http.client.request.body.codec.avg1`, `http.client.request.body.codec.avg5`, `http.client.request.body.codec.avg15` and `http.client.request.body.codec.threads`. `http.client.request.body.codec.threads` is not measured for this group and reads 0.
- The metrics have no labels, except `error_type` (the exception class) for failed calls in Prometheus; so there are no Zabbix discovery rules and no LLD macros.

## Template

- File `templates/zabbix7/zorka_http_codec.yaml`; templates `Zorka http.codec` and `Zorka http.codec active`; items: the calls, errors, times and peak threads (reads 0, see Metrics) of the three metrics.

## Limits

- `RestTemplate` and `RestClient` bodies are not recorded: their converters run before and after the request is executed, outside the client Span.
- `WebClient` response bodies are not recorded: they are decoded after the client Span ended, at the response head.
- `Flux` request bodies (JSON arrays and streams read element by element) are not recorded: the tokenizer makes no codec call per value.
- Streaming responses (`text/event-stream`, `application/x-ndjson`, `application/stream+json`) of WebFlux, and `WebClient` request bodies of these types, are not recorded.
- Parts of a multipart request (`@RequestPart`) are not recorded, on Spring MVC or on WebFlux: a part is not the request body.
- Encoders other than the Jackson ones, multipart bodies, forms and resources are not recorded on WebFlux and `WebClient`. JSON or XML libraries that the application calls directly are never recorded.
- Body contents are never read or recorded. Unsupported backends: none, see `docs/UNSUPPORTED_BACKENDS.md`.
