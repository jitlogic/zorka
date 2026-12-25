---
layout: docs
title: "Probe Group ai"
short: "ai"
comment: "Spring AI chat and embedding model calls"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 95
---

The Probe Group `ai` records the calls of Spring AI chat and embedding models. Each outermost `ChatModel.call` and
`EmbeddingModel.call` is one `http` client Span with OpenTelemetry `gen_ai.*` attributes (operation, provider, models,
tokens, finish reason) and feeds a duration metric and a token counter. The HTTP request to the provider adds its URL and
status to that Span instead of opening a second one. Prompts, replies and embeddings are never read. Module
`libs/springai` registers the group; its Module Trigger is `org.springframework.ai`, so it is created when the application
loads Spring AI (or list it in `modules`).

## Key and default

- Key `ai.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `ai.instrument = no` no Spring AI Probe is registered, no `gen_ai` metric is exported, and the provider request is an ordinary client Span of [http.client](http.client.md).
- The metrics work with the tracer off or with `http.trace = no` too; only the Span needs them. No data options and no obsolete keys.

## Libraries and Boot lines

- Library Spring AI 1.0 to 2.1 (`spring-ai-model` and the provider artifacts such as `spring-ai-openai`), paired with the version table: Boot 3.4 with 1.0.0, 3.5 with 1.1.0, 4.1 with 2.0.0, 4.2 with 2.1.0. Boot 3.0 to 3.3 and 4.0 have no Spring AI pairing. Spring AI has no `javax` or `jakarta` type in the hooked methods.
- The e2e stack `web-reactive` calls the OpenAI chat and embedding models: over `RestClient` on 1.x, over OkHttp on 2.x.

## Probes

- Probe `SPRING_AI_CHAT`: hooks `org.springframework.ai.chat.model.ChatModel#call(Prompt)` in every implementing class; records operation `chat`, the provider, both models, input and output tokens and the finish reason.
- Probe `SPRING_AI_EMBEDDING`: hooks `org.springframework.ai.embedding.EmbeddingModel#call(EmbeddingRequest)` in every implementing class; records operation `embeddings`, the provider, both models and the input tokens.
- Both are outer client begin points of [http.client](http.client.md) (re-entry guard `http.client`): only the outermost call of a thread records, so the convenience overloads (`call(String)`, `embed(...)`) and an application's decorator around a model give one Span and one count.
- Probe `SPRING_AI_ERROR`: hooks the same two methods, only when they throw, and without the guard. It records nothing; it keeps the exception message out of every record (see Privacy under Limits), also where the two Probes above do not run.

## Trace Types and attributes

- Trace Type `http`, `span.kind` `CLIENT`. `http.request.method`, `url.full`, `server.address`, `server.port` and `http.response.status_code` come from the HTTP client beneath the call, which also sends the trace context; Spring AI's retries count in `http.request.resend_count`. The URL is the one of the first request.
- `gen_ai.operation.name`: `chat` or `embeddings`.
- `gen_ai.provider.name`, from the class name of the outermost model: `OpenAi…` gives `openai`, `AzureOpenAi…` gives `azure.ai.openai`, `Anthropic…` gives `anthropic`, `Bedrock…` gives `aws.bedrock`, `VertexAi…` gives `gcp.vertex_ai`, `GoogleGenAi…` gives `gcp.gen_ai`, `MistralAi…` gives `mistral_ai`, `DeepSeek…` gives `deepseek`. Any other class gives its simple name in lower case without `ChatModel` or `EmbeddingModel` (`OllamaChatModel` gives `ollama`), or `_OTHER` when nothing is left. An application's own decorator is therefore its own provider: `CachingChatModel` gives `caching`.
- `gen_ai.request.model`: the model of the request's options, else of the default options of the outermost model; absent when neither names one. `gen_ai.response.model`: the model the provider reported.
- `gen_ai.usage.input_tokens` and, for chat only, `gen_ai.usage.output_tokens`: the usage the provider reported. Spring AI fills a missing count with 0, so a count of 0 is treated as not reported and left out.
- `gen_ai.response.finish_reasons`: chat only, the finish reason of the first result in lower case (`stop`, `length`, `tool_calls`).
- `error.type`: the exception class of a failed call. `exception.message` is left out (limits: see Privacy under Limits), because Spring AI puts the provider's response body, which may quote the prompt, into the exception message; the exception stored in the Span and in the Call Tree has no message either. When the exception leaves the application's code, itself or wrapped in another one, every other record that sees it (the enclosing server request) holds no message of it, neither in `exception.message` nor in its Call Tree, and keeps `error.type`.

## Metrics

- Metric `gen_ai.client.operation.duration` (seconds): Prometheus `gen_ai_client_operation_duration_seconds` with labels `gen_ai_operation_name`, `gen_ai_provider_name`, `gen_ai_request_model`; failed calls are its errors, with `error_type` = the exception class name. Zabbix keys `gen_ai.client.operation.calls[{#GEN_AI_OPERATION_NAME},{#GEN_AI_PROVIDER_NAME},{#GEN_AI_REQUEST_MODEL}]`, `gen_ai.client.operation.errors`, `gen_ai.client.operation.time`, `gen_ai.client.operation.max`, `gen_ai.client.operation.avg1`, `gen_ai.client.operation.avg5`, `gen_ai.client.operation.avg15`, `gen_ai.client.operation.threads` with the same arguments, and `gen_ai.client.operation.discovery`, LLD macros `{#GEN_AI_OPERATION_NAME}`, `{#GEN_AI_PROVIDER_NAME}`, `{#GEN_AI_REQUEST_MODEL}`. `gen_ai.client.operation.threads` is not measured for this group and reads 0.
- Metric `gen_ai.client.token.usage` (tokens): Prometheus `gen_ai_client_token_usage_total` with the same labels and `gen_ai_token_type` (`input`, `output`). It is a counter of tokens, not the histogram OpenTelemetry defines: its value is the sum of that histogram. Zabbix keys `gen_ai.client.token.count[{#GEN_AI_OPERATION_NAME},{#GEN_AI_PROVIDER_NAME},{#GEN_AI_REQUEST_MODEL},{#GEN_AI_TOKEN_TYPE}]` and `gen_ai.client.token.discovery`, with LLD macro `{#GEN_AI_TOKEN_TYPE}` besides the three above.
- A call that sends an HTTP request through a client the agent traces also counts in `http.client.request.duration`, once; a call without one (in-process embeddings, a decorator that answers from its cache) does not, unless it fails. Missing arguments sum all series. An application that takes model names from its users should bound them: each name is a series, up to `metrics.series.max`.

## Template

- File `templates/zabbix7/zorka_ai.yaml`; templates `Zorka ai` and `Zorka ai active`; items with the totals of `gen_ai.client.operation` and `gen_ai.client.token`, and one discovery rule per family: calls, errors and times per operation, provider and model, tokens also per token type.

## Limits

- Privacy: prompts, messages, instructions, media, tool definitions, replies, embedding vectors, lengths derived from them and the provider's native usage object are never read, in any setting. The one exception is a failed call, whose exception message may hold the provider's response body and so quote the prompt. The agent leaves that message out by class name ([`tracer.exception.message.exclude`](../common/tracer.md)): the Span, its Call Tree and `exception.message` hold no message for an exception whose class, or the class of one of its causes, starts with a listed prefix. Class, stack trace and cause are still recorded. The default covers Spring AI 1.x (`org.springframework.ai.`, e.g. `NonTransientAiException` and `TransientAiException`, which hold the response body) and Spring AI 2.x, which lets the SDK's own exceptions out, whose messages hold the response body too (`com.openai.errors.`, `com.anthropic.errors.`, `com.google.genai.errors.`). This holds with `ai.instrument` on or off and for a failed `stream`. The provider SDK of any other model (for example AWS Bedrock) is not in the default: add its prefix if its messages quote the request, and keep the default prefixes in the value.
- With `ai.instrument` on, no attribute, metric, Zabbix value or stored exception holds the message of any exception that leaves a hooked `call` method, or of one of its causes, whatever its class and whatever `tracer.exception.message.exclude` says. The agent remembers these exceptions, their causes included, up to `tracer.async.max` (at least 1000) at a time while the application still holds them; when more are held, it forgets the earlier ones, and a record submitted after that holds the message of a class outside the list. So does an exception the application makes itself with the provider's text and without the cause. The rule also holds for a call made inside another traced client request (an OkHttp or `RestTemplate` interceptor that asks a model). Such a call has no Span of its own, and under `RestTemplate` or `RestClient` it is in no `gen_ai` metric either.
- `stream(Prompt)` is not covered: it returns a `Flux` at once and the usage arrives in the last chunk on another thread, which a Probe cannot observe without wrapping the `Flux`. A stream keeps the client Span of its HTTP request, without `gen_ai.*` attributes, and is in neither metric.
- In Spring AI 1.x a model runs its tool calls inside `call`, so all rounds with the provider are one Span: rounds after the first count as re-sends, and so do HTTP requests the tools make on the same thread. The usage is what Spring AI reports for the whole call.
- A model without HTTP (in-process embeddings) gives a client Span with `gen_ai.*` attributes only, without URL and status, and no call in `http.client.request.duration`. When it fails, it counts there as one failed call without address, because the agent cannot tell it from a request whose connection failed.
- A model of the application's own that blocks on Spring's `WebClient` over Reactor Netty is like a model without HTTP: the request inside the model call is not observed, so URL, status and re-sends are missing and no trace context is sent. The same holds for any HTTP client the agent does not see: the successful calls over it are missing from `http.client.request.duration` while the failed ones count there, so take the error rate of such a model from `gen_ai.client.operation.duration`.
- The first HTTP request on the calling thread gives the URL, except one made by a `RestClient` interceptor: when a provider's SDK first fetches an access token there, `url.full` and `server.address` are the token server's, and the model request counts as a re-send.
- `ChatClient`, advisors, tool calls, vector stores, image, audio, moderation and MCP models have no Spans or attributes of their own.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
