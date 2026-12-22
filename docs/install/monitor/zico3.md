---
layout: docs
title: "Installing ZICO 3.x collector"
short: "Zico 3.x"
comment: "installation and configuration"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 50
doc-idx-3: 65
---

ZICO 3 is the trace collector of Zorka: it receives traces from agents, keeps them in memory, in JSON files or in
Elasticsearch, and shows them in a web console. It is a Java 21 Spring Boot application, a single `zico.jar`.
Agents and the web console use the same port (8640 by default).

ZICO 3 replaces ZICO 1.x and 2.x. It does not read their data or their Elasticsearch indexes, so it starts with an
empty Store.

## Requirements

- zico runs on JDK 21.
- The agent is unchanged by ZICO 3: Java 8 bytecode inside the monitored JVM, so the application keeps its JDK (the
  newest stated as supported is JDK 17, see `CHANGES.md`).

## Building zico.jar

There is no binary release of ZICO 3 yet: build it from the source tree. Run from the root of the source tree (the
Maven Wrapper downloads Maven):

```sh
./mvnw package -pl backend/zico-app -am -DskipTests
java -jar backend/zico-app/target/zico.jar --version
```

The second command prints the version (`zico 3.0.0-SNAPSHOT`). Without `-DskipTests` the build also runs the tests (no Docker needed:
Elasticsearch is simulated in memory).

## Running

Install zico in `/opt/zico`:

- `/opt/zico/zico.jar` — the jar built above;
- `/opt/zico/config/application.yml` — your configuration (see below);
- `/opt/zico/data/spans/` and `/opt/zico/log/` — the files Store and the Raw Dump, created by zico.

```sh
mkdir -p /opt/zico/config
cp backend/zico-app/target/zico.jar /opt/zico/zico.jar
cd /opt/zico
java -jar zico.jar
```

zico reads `config/application.yml` from its working directory; to keep it elsewhere, add
`--spring.config.additional-location=file:/etc/zico/` (a directory with an `application.yml`). There is no reload:
restart zico after changing the configuration.

Check that it is up (no login needed; the reply contains `"status":"UP"`). Metrics are at `/actuator/prometheus`:

```sh
curl -sf http://localhost:8640/actuator/health
```

With no `zico.security.users` configured, zico creates the user `admin` with a random password and logs it once, on
every such start:

```
No zico.security.users configured: generated local user 'admin' (ADMIN) with password <password>; set zico.security.users to replace it.
```

To run zico as a service, create a system user `zico` that owns `/opt/zico` (`useradd`, `chown`) and install this
systemd unit as `/etc/systemd/system/zico.service`:

```ini
[Unit]
Description=zico trace collector
After=network.target

[Service]
User=zico
WorkingDirectory=/opt/zico
ExecStart=/usr/bin/java -jar /opt/zico/zico.jar
SuccessExitStatus=143
Restart=on-failure

[Install]
WantedBy=multi-user.target
```

Then run `systemctl daemon-reload` and `systemctl enable --now zico`.

## Configuration

Settings are in `config/application.yml`. zico settings live under `zico.*`; sizes are written like `512MB`, durations like `15m` or `7d`.
Only the main settings are listed here; `backend/README.md` in the source tree lists every `zico.*` key.

Port and TLS (standard Spring Boot settings):

- `server.port` — port for agents and the console, default `8640`.
- `server.ssl.*` — TLS for agents and the console (`server.ssl.certificate`, ...); agents then use `https`.

Store (where Spans are kept):

- `zico.store.type` — `memory` (default; lost on restart), `files` or `elastic`.
- `zico.store.memory.max-size` — cap of the memory Store, default `256MB`; the oldest Spans are dropped.
- `zico.store.files.dir` — files Store: directory of the segments, default `data/spans`.
- `zico.store.files.segment-size` — a new segment starts at this size, default `64MB`.
- `zico.store.files.compress` — `none` (default) or `gzip` for new segments.
- `zico.store.files.max-size` — size of all segments on disk, default `1GB`; the oldest are deleted beyond it.
- `zico.store.files.max-age` — delete segments older than this (for example `7d`); default: no limit.
- `zico.store.elastic.url` — Elasticsearch 8.x or 9.x, default `http://localhost:9200`.
- `zico.store.elastic.username` and `zico.store.elastic.password`, or `zico.store.elastic.api-key` — credentials.
- `zico.store.elastic.ssl-bundle` — name of a `spring.ssl.bundle.*` bundle that trusts the Elasticsearch certificate.
- `zico.store.elastic.index-prefix` — default `zico`; zico creates the indexes `zico-spans-000001` and on.
- `zico.store.elastic.index-size` and `zico.store.elastic.index-count` — size of an index before a new one starts (`16GB`)
  and how many indexes are kept (`16`).

The Elasticsearch role and CA certificate setup is in `backend/README.md`.

Collector and Raw Dump (a file with every agent request, for diagnostics and for `replay`, see below):

- `zico.collector.session-timeout` — an idle agent session is dropped after this time, default `15m`.
- `zico.collector.max-body-size` — largest request body from an agent, default `16MB`.
- `zico.dump.enabled` — write the Raw Dump, default `false`.
- `zico.dump.path` — the Raw Dump file, default `log/agent-dump.jsonl`, relative to the working directory.

A complete `config/application.yml` for a files Store and one user; replace the password hash with the output of
`passwd` (see below) and keep the quotes around it:

```yaml
server:
  port: 8640

zico:
  security:
    users:
      - username: alice
        password: "{bcrypt}$2a$10$replace-with-the-output-of-passwd"
        roles: [ADMIN]
  store:
    type: files
    files:
      dir: data/spans
      segment-size: 64MB
      max-size: 1GB
  collector:
    session-timeout: 15m
    max-body-size: 16MB
  dump:
    enabled: false

management:
  endpoints:
    web:
      exposure:
        include: health,prometheus
```

## Users and sign-in

- Local users are listed in `zico.security.users`: `username`, `password` (a `{bcrypt}` hash) and `roles`. Roles are
  `USER` (read the console and the JSON API) and `ADMIN` (also admin actions); the default is `[USER]`.
- Make a hash with `echo secret | java -jar zico.jar passwd`; it prints the `{bcrypt}` line for `password`. On a
  terminal it asks for the password twice instead.
- The console has its own login page; the JSON API under `/api/` takes HTTP Basic with the same users.
- `/agent/**`, where agents send traces, needs no login: restrict access to it at the network level (firewall or
  reverse proxy).

With a single OAuth2/OIDC registration under `spring.security.oauth2.client.*`, zico runs in SSO Mode: the console signs
users in through your identity provider (Keycloak, Okta, Google and so on) and the local login page is not used. A
registration for any OIDC provider:

```yaml
spring.security.oauth2.client:
  registration:
    corp: { client-id: "...", client-secret: "...", scope: [openid, profile, email] }
  provider:
    corp: { issuer-uri: "https://sso.example.com/realms/main" }
```

Register zico at the provider with the redirect URI `https://zico.example.com/login/oauth2/code/corp` (`corp` is the
registration id). Roles come from `zico.security.oauth2.rules`; a user matching no rule gets no access:

```yaml
zico:
  security:
    oauth2:
      rules:
        - { role: ADMIN, groups: [zico-admins] }
        - { role: USER, email-domains: [example.com] }
```

## Configuring the agent

Add these lines to `zorka.properties` of the agent (see [Tracer](../common/tracer.md)); `zico.example.com` is the
host that runs zico and `myapp` names the monitored service in the console:

```properties
modules = init, apache/tomcat, libs/spring, jdbc/h2, apache/httpclient
zabbix = no
tracer = yes
tracer.type = local
tracer.net.http.url = http://zico.example.com:8640
tracer.distributed = yes
tracer.propagation = zipkin
tracer.min.trace.time = 0
agent.attrs.local.service = myapp
```

- `modules` — Modules for the server and libraries of the application. This line is an example for
  Tomcat with Spring, H2 and Apache HttpClient; pick your own, see [Built-in Modules](../common/modules.md)
  (Modules are also created automatically when their classes load, so the line can often be left out).
- `zabbix = no` — the agent opens a Zabbix listener by default, which zico does not need.
- `tracer = yes` — turns the tracer on; `tracer.type = local` is the tracer type the agent uses by default.
- `tracer.net.http.url` — the collector URL: host and port of zico, `https` when TLS is on.
- `tracer.distributed = yes` and `tracer.propagation = zipkin` — bind traces of several applications into one trace.
- `tracer.min.trace.time = 0` — send every trace; raise it (ms) to send only slower ones.
- `agent.attrs.local.service` — the service name that the console shows and filters on.
- `tracer.net.http.qlen` (default 4096, not in the example) — length of the queue between the traced threads and the
  thread that sends records to zico. A record that finds the queue full is dropped, counted in `TracesDropped` (not in
  `TracesSubmitted`) and the agent logs a warning once a minute. Raise it when bursts of asynchronous work (messaging,
  reactive calls) end many Spans at once. The queue costs heap, about 28.8 MiB when full at the default; see [tracer.md](../common/tracer.md).

## Command-line tools

`java -jar zico.jar` with no arguments starts the server. With a command it runs a tool and exits; `--help` prints the
usage of zico and of every command, `--version` the version of the jar. Exit codes of the tools: `0` done, `1` nothing
found, `2` any error (the message goes to stderr).

- `passwd` — makes a password hash (see above).
- `search` — searches the files Store directory (read only, zico may be running) and prints Spans newest first, as JSON
  lines or with `--format table`; exits 1 when nothing matches.
- `show` — prints one Trace; exits 1 when the Trace is not found.
- `replay` — sends a Raw Dump file to a running zico; exits 0 when every entry was accepted.

```sh
echo secret | java -jar zico.jar passwd
java -jar zico.jar search --dir /opt/zico/data/spans --format table
java -jar zico.jar show --dir /opt/zico/data/spans e510919ee436643e6ff5f80e5f8357a2
java -jar zico.jar replay /opt/zico/log/agent-dump.jsonl --url http://127.0.0.1:8640
```

`search` filters with `--errors`, `--min-duration 500ms`, `--since 1h`, `--until`, `--trace`, `--attr k=v`, `--text`,
`--roots-only` and `--limit`; `show` takes an optional Span ID and `--spans`, `--tree` or `--stats`. `replay` needs a
Raw Dump (`zico.dump.enabled`) and prints `{"sent":2,"accepted":2,...}`.

## More

`backend/README.md` in the source tree describes everything this page leaves out:

- every `zico.*` key, including `zico.ui.*` (console filters and Trace Types);
- Elasticsearch access (role, user, API key) and TLS; SSO Mode providers, rule conditions, reverse proxies, sign-out;
- the JSON API and the columns of `--format table`.
