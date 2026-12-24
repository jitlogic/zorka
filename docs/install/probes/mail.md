---
layout: docs
title: "Probe Group mail"
short: "mail"
comment: "outgoing mail: Spring Mail and Jakarta/Java Mail"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 16
---

The Probe Group `mail` traces and counts outgoing mail: every send through Spring's `MailSender` or `JavaMailSender`,
or through `Transport` of Jakarta Mail and Java Mail, is one `mail` Span with the SMTP server and the number of
messages, and one record of the metric `mail.client.operation.duration`. Addresses, subjects, headers and content of
the messages are never read. Module `mail` registers it; its Module Triggers are `jakarta.mail`, `javax.mail` and
`org.springframework.mail`, so it is created when the application loads mail (or list it in `modules`).

## Key and default

- Key `mail.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `mail.instrument = no` no mail Probe is registered and `mail.client.operation.duration` is not exported. No data options and no obsolete keys.
- With `tracer = no` the Probes are registered for the metric only. `span.kind` is set only with `tracer.distributed = yes`.

## Libraries and Boot lines

- Library spring-context-support, versions 6.0 to 7.1 (`jakarta`), on the Boot lines 3.0 to 4.2. The `javax` versions (Spring 5) have the same class names and are hooked too; they have no e2e stack.
- Library jakarta.mail-api 2.1 with Angus Mail 1.0 to 2.0, as paired with the Boot lines; `javax.mail` is hooked too, with no e2e stack. Any other `Transport` provider is covered, because the hooks are on the `Transport` class.

## Probes

- Probe `MAIL_SPRING_SEND`: hooks every `send` of an implementation of `org.springframework.mail.MailSender` (`JavaMailSender` included), the same name under `javax` and `jakarta` Spring; records the server of the sender and the number of messages.
- Probe `MAIL_TRANSPORT_SEND`: hooks the static `javax.mail.Transport#send` and `jakarta.mail.Transport#send`; records the server of the message's session, or of the system properties when it has none.
- Probe `MAIL_TRANSPORT_SEND_MESSAGE`: hooks `sendMessage` of every subclass of `javax.mail.Transport` and `jakarta.mail.Transport` (the SMTP transports of Angus Mail among them); records the server of the transport.
- A send that passes through several of these (Spring calls `sendMessage`, static `send` calls `sendMessage`, a wrapper of the application calls a `JavaMailSender`) is one Span and one metric record, made by the outermost call.

## Trace Types and attributes

- Trace Type `mail`; technology attribute `mail.operation` (`send`); attributes `mail.message.count` (the length of the array of messages, else 1), `server.address` and `server.port` (when known), `span.kind` `CLIENT` (with distributed tracing). A send that throws has `error.type` (the class of the exception) and the error mark.
- The server is the one configured on the sender or transport, else in the mail properties (`mail.smtp.host`, `mail.host`, `mail.smtp.port`), else `localhost` and the default port of the protocol (25, or 465 for `smtps` or `mail.smtp.ssl.enable = true`). It is taken as configured: no DNS lookup, and no user name is read.
- A send outside any trace starts a trace of its own. Every Span carries the agent attributes (`agent.attrs.*`). Names are described in `install/common/names.md`.
- The duration is that of the outermost call: a Spring send and a static `send` include connecting; `sendMessage` alone does not include the application's own `connect`.

## Metrics

- Metric `mail.client.operation.duration` (seconds, one per send): Prometheus `mail_client_operation_duration_seconds_count`, `_sum` and the other series of the histogram with labels `server_address` and, for failed sends, `error_type`.
- Zabbix keys `mail.client.calls[{#ADDRESS}]`, `mail.client.errors`, `mail.client.time`, `mail.client.max`, `mail.client.avg1`, `mail.client.avg5`, `mail.client.avg15`, `mail.client.threads` with the same argument, and `mail.client.discovery`, LLD macro `{#ADDRESS}`; without an argument they sum all servers (`mail.client.calls[]`). `mail.client.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_mail.yaml`; templates `Zorka mail` and `Zorka mail active`; items with the totals of `mail.client` and the discovery rule `mail.client.discovery[]` with every statistic per server.

## Limits

- A `MailSender` without the getters of `JavaMailSenderImpl` (`getHost`, `getPort`, `getProtocol`) that is the outermost call, such as a wrapper of the application or a JDK proxy around the sender, has no `server.address` and `server.port`, and its metric series has no `server_address` label.
- With JavaMail 1.4, which has no `Message.getSession()`, a static `Transport.send` records the server from the system properties, `localhost` unless they are set, not from the message's session.
- `MAIL_SPRING_SEND` matches by method name, so send helpers of a `MailSender` class may be matched too: a helper such as `send(String, String)` that is the outermost call makes the `mail` Span; for a `send()` without arguments, or a static `send` with one, the agent logs an `ERROR` (`refers to argument(s) beyond method argument list`) and leaves that method alone.
- With spring-context-support 6.1 and later, a `MimeMessagePreparator` that throws before any message is handed to the sender's `send` may leave no Span and no metric record.
- The tracer records the message of an exception as the mail provider wrote it, which can quote an address; `tracer.exception.message.exclude` leaves the messages of exception classes out.
- No trace header is written into messages, so a trace does not continue into the mail they reach.
- Not recorded: the phases of a send, message sizes, SMTP status codes and the failures of single messages of a batch. `testConnection()` and `connect` alone are no Spans.
- Receiving mail (IMAP and POP3 stores and folders, mail inbound adapters) is not covered.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.

## See also

- [Probe Group integration](integration.md)
- [Probe Group camel](camel.md)
- [Probe Group cloud](cloud.md)
