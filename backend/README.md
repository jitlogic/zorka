Trace collection and presentation for Zorka.

**zico** receives traces from the Zorka agent, keeps them in memory, Elasticsearch or JSON files, and shows
them in a server-rendered web console. It is a Java 21 Spring Boot application, built from modules that can be
reused (for example to test the agent):

| Module | Content |
|---|---|
| `zico-app` | the application `zico.jar`: controllers, security, agent endpoint, Store selection, command line |
| `zico-console` | the web console and the reading JSON API: templates and static files behind one class, `Console`, that takes requests and gives responses. Its links work at any mount path, and its pages have no inline script or style, so they work under a strict Content Security Policy. Java 17; must not depend on Spring, the servlet API or (outside its tests) a JSON library, which the build enforces |
| `zico-collector` | traces from the agent protocol into Spans, the Store interface and the memory Store. Java 17; no Spring |
| `zico-store-files`, `zico-store-elastic` | the other Stores |
| `zico-testkit` | builds and replays agent traffic for tests |

## Build and test

Requires JDK 21. The Maven Wrapper downloads Maven; no other tool is needed. Commands run from the repository root
(the parent of `backend/`).

```sh
./mvnw package -pl backend/zico-app -am   # builds the single executable backend/zico-app/target/zico.jar
./mvnw verify    # builds and runs the unit and integration tests; Elasticsearch is simulated in memory, no Docker needed
```

`./mvnw install -DskipTests && ./mvnw -pl backend/zico-app spring-boot:test-run` starts a demo console on port 8640
with demo data and one user, `demo` / `demo`.

## Run

```sh
java -jar zico.jar
```

zico listens on port 8640 for both agents and the web console. Configuration is read from
`application.yml`; put your own in `./config/application.yml` under the working directory (with the sample unit below,
`/opt/zico/config/`), or point to another location
with `--spring.config.additional-location=file:/etc/zico/`. There is no reload: restart zico after changing it.

Health and metrics: `/actuator/health`, `/actuator/prometheus`.

## Command line

`java -jar zico.jar <command>` starts the server or runs a tool command. A tool command starts no Spring context, so
it is fast (well under a second to start) and prints only its result on stdout. Log lines (WARN and above,
`logback-cli.xml`) and error messages go to stderr.

Which one runs is decided by the first argument:

| First argument | Runs |
|---|---|
| none | the server |
| `serve` | the server; the other arguments pass to it unchanged |
| starts with `--`, other than `--help` / `--version` (e.g. `--server.port=9000`) | the server, with all arguments unchanged |
| anything else (`search`, `show`, `replay`, `passwd`, `-h`, `--help`, `--version`, a typo) | a tool command |

`--help` (`-h`) on `zico` and on every command prints its usage; `--version` prints the version of the jar.

**Exit codes** of the tool commands: `0` done (something was found, every entry accepted), `1` nothing found (or an
empty Raw Dump), `2` any error: a usage error, an invalid value, an unreadable directory or file, an I/O error. The
message goes to stderr as `zico: <message>`.

### `search`

```sh
java -jar zico.jar search --dir D [--trace ID] [--errors] [--min-duration 500ms] [--attr k=v]... [--text S] \
    [--since 1h|ISO] [--until 1h|ISO] [--limit N] [--roots-only] [--format json|table]
```

Searches a files Store directory (`zico.store.files.dir`; read only, the server may be running) and prints Spans,
newest first. All filters must match.

| Option | Meaning |
|---|---|
| `--dir D` | the Store directory (required) |
| `--trace ID` | Trace ID, 16 or 32 hex digits |
| `--errors` | only Spans in error |
| `--min-duration 500ms` | at least this long; units `ms`, `s`, `m`, `h`, `d` with an integer amount |
| `--attr k=v` | attribute equals value; repeatable, all must match |
| `--text S` | case-insensitive substring of `class.method` or of an attribute key or value |
| `--since T`, `--until T` | start time: `since` inclusive, `until` exclusive. `T` is a duration ago (`1h`) or an ISO-8601 instant with zone or offset (`2026-12-17T10:00:00Z`) |
| `--limit N` | at most N Spans, 1-10000, default 100 |
| `--roots-only` | only Root Spans |
| `--format json\|table` | `json` (default) or `table` |

JSON output is one object per line: the keys of a line of the files Store (`v, traceId, spanId, parentId, ts, tsMillis,
durationNs, calls, recs, errors, error, type, class, method, attrs, exception`; see `docs/dev/files-format.md`) without
`tree`. Exit `1` with empty stdout when nothing matches.

### `show`

```sh
java -jar zico.jar show --dir D <traceId> [<spanId>] [--spans|--tree|--stats] [--format json|table]
```

Without `<spanId>` the default is `--spans`; with one it is `--tree`.

| View | JSON output |
|---|---|
| `--spans` | `{"traceId":T,"spanCount":n,"roots":[N...]}`; N is the Span object of `search` plus `"children":[N...]`. Spans whose parent is not stored are extra roots |
| `--tree` | the Call Tree of the Span: `{"method","durationNs","offsetNs","error","attrs","exception","children"}` per Method Call, as `/api/traces/{traceId}/spans/{spanId}/tree` |
| `--stats` | `[{"method","calls","errors","totalNs","minNs","maxNs","avgNs"}...]` by `totalNs` descending, as `.../stats` |

`--spans` takes no `<spanId>`. `--tree` and `--stats` without a `<spanId>` use the Trace's single Root Span; a Trace with
no Root Span or with several exits `2` and lists the Span IDs. Exit `1`: the Trace (or Span) is not found.

### `--format table`

For people, on `search` and `show`. Columns are separated by two spaces under a header row; nothing is printed when
nothing is found. Durations read `850µs`, `12.3ms`, `1.25s`; times are in the system time zone,
`yyyy-MM-dd HH:mm:ss.SSS`.

- `search` and `show --spans`: `TIME  DURATION  TRACE  SPAN  E  TYPE  SERVICE  CLASS.METHOD`. `E` is `!` for a Span in
  error, `SERVICE` is the attribute `local.service`. `show --spans` indents `CLASS.METHOD` by two spaces per tree level.
- `show --tree`: `DURATION  %OF-SPAN  METHOD`, one Method Call per line, indented by two spaces per level; a Method Call
  that holds an exception is followed by a line `! <class>: <message>`.
- `show --stats`: `CALLS  ERRORS  TOTAL  AVG  MIN  MAX  METHOD`, by total time descending.

### `replay`

```sh
java -jar zico.jar replay <dump.jsonl> [--url http://127.0.0.1:8640]
```

Sends every entry of a Raw Dump (`zico.dump.path`) to `--url`, in file order, and prints
`{"sent":n,"accepted":n,"unauthorized":n,"failed":n}`. A 2xx reply counts as `accepted`, 401 as `unauthorized`, any other
reply or a connection error as `failed`. Exit `0` when every entry was accepted, `1` when the file has no entries, `2`
otherwise.

A trace equal to the last one stored for its Agent Session (same trace id and Span ids) is accepted but not stored again,
so a second replay of a dump holding a single trace, within the session timeout, adds nothing.

### `passwd`

```sh
echo secret | java -jar zico.jar passwd
```

Prints the `{bcrypt}` hash of a password for `zico.security.users`. On a terminal it asks twice without echo (an empty
password or a mismatch exits `2`); otherwise it reads one line from stdin.

## Configuration

zico settings live under `zico.*`; sizes are written like `512MB` or `2GB`. Every `zico.*` key is listed here
(a test fails when one is missing).

| Key | Default | Description |
|---|---|---|
| `zico.security.enabled` | `true` | `false` turns security off: every request is permitted without login (development, tests). |
| `zico.security.users` | none | Local users: list of `username`, `password` (`{bcrypt}` hash) and `roles` (`USER`, `ADMIN`; default `[USER]`). See [Security](#security). |
| `zico.security.oauth2.default-role` | `NONE` | SSO Mode: role of a user that matches no rule (`NONE`, `USER`, `ADMIN`). See [SSO Mode](#sso-mode). |
| `zico.security.oauth2.groups-claim` | `groups` | SSO Mode: OIDC claim (ID token or userinfo) holding the user's groups, a string or a list. |
| `zico.security.oauth2.rules` | none | SSO Mode: role-mapping rules, list of `role` (`USER`, `ADMIN`) and conditions `registration`, `emails`, `email-domains`, `logins`, `groups`. See [SSO Mode](#sso-mode). |
| `zico.store.type` | `memory` | Where Spans are kept: `memory` (lost on restart), `files` or `elastic`. A type not built into this zico stops it at startup. |
| `zico.store.memory.max-size` | `256MB` | Memory Store: cap of the stored Spans' estimated size; the oldest Spans are evicted beyond it. |
| `zico.store.files.dir` | `data/spans` | Files Store: directory of the JSON Lines segments (format: [docs/dev/files-format.md](../docs/dev/files-format.md)); created if missing. |
| `zico.store.files.segment-size` | `64MB` | Files Store: a new segment starts when the uncompressed bytes of the current one reach this size (and after a restart). |
| `zico.store.files.compress` | `none` | Files Store: compression of new segments, `none` (`.jsonl`) or `gzip` (`.jsonl.gz`). Existing segments stay readable either way. |
| `zico.store.files.max-size` | `1GB` | Files Store: on-disk size of all segments; the oldest segments are deleted beyond it. Must not be smaller than `segment-size`. |
| `zico.store.files.max-age` | none | Files Store: segments last modified longer ago (e.g. `7d`) are deleted; unset = no age limit. |
| `zico.store.elastic.url` | `http://localhost:9200` | Elasticsearch Store: base URL of Elasticsearch 8.x or 9.x (OpenSearch is not supported). See [Elasticsearch](#elasticsearch). |
| `zico.store.elastic.username` | none | Elasticsearch Store: Basic auth user. |
| `zico.store.elastic.password` | none | Elasticsearch Store: Basic auth password. |
| `zico.store.elastic.api-key` | none | Elasticsearch Store: API key (the `encoded` value); cannot be combined with `username`/`password`. |
| `zico.store.elastic.ssl-bundle` | none | Elasticsearch Store: name of a Spring Boot SSL bundle (`spring.ssl.bundle.*`) that trusts the Elasticsearch certificate; unset = the JDK trust store. |
| `zico.store.elastic.insecure` | `false` | Elasticsearch Store: accept any certificate and host name (testing only; logged as a warning); cannot be combined with `ssl-bundle`. |
| `zico.store.elastic.connect-timeout` | `5s` | Elasticsearch Store: TCP connect timeout. |
| `zico.store.elastic.read-timeout` | `30s` | Elasticsearch Store: time to wait for a response. |
| `zico.store.elastic.index-prefix` | `zico` | Elasticsearch Store: indexes are `<index-prefix>-spans-000001`, `-000002`, ...; lowercase letters, digits, `_` and `-`. |
| `zico.store.elastic.shards` | `1` | Elasticsearch Store: primary shards of new indexes. |
| `zico.store.elastic.replicas` | `0` | Elasticsearch Store: replicas of new indexes. |
| `zico.store.elastic.index-size` | `16GB` | Elasticsearch Store: the active index is rotated when its primary store size exceeds this. |
| `zico.store.elastic.index-count` | `16` | Elasticsearch Store: the oldest indexes are deleted while more than this many exist. |
| `zico.store.elastic.batch-size` | `500` | Elasticsearch Store: most Spans per bulk request. |
| `zico.store.elastic.flush-interval` | `1s` | Elasticsearch Store: a bulk request is sent at the latest this long after its first Span arrived. Spans become searchable after this plus the index refresh (1 s). |
| `zico.store.elastic.queue-size` | `10000` | Elasticsearch Store: Spans waiting to be written; when full, new Spans are dropped and a warning is logged (at most once a minute). |
| `zico.store.elastic.terms-size` | `1000` | Elasticsearch Store: most attribute names and values returned by the attribute lookups. |
| `zico.store.elastic.rotation-check-interval` | `30s` | Elasticsearch Store: how often the active index size is checked for rotation and the index count for deletion. |
| `zico.collector.session-timeout` | `15m` | An Agent Session idle this long is dropped; the agent then resends its Symbols. |
| `zico.collector.max-body-size` | `16MB` | Largest agent request body; a larger one gets 202 and is counted in `zico_agent_rejected_total{reason="too-large"}`. |
| `zico.dump.enabled` | `false` | Append every agent request to the Raw Dump (one JSON line each, replayable with `replay`). |
| `zico.dump.path` | `log/agent-dump.jsonl` | Raw Dump file, relative to the working directory; parent directories are created. No rotation. |
| `zico.ui.page-size` | `50` | Spans per page of the Trace list, and default `limit` of `/api/spans` (1–1000). |
| `zico.ui.filter-defs` | `component`, `local.service` | Console filter menus, one per attribute: list of `attr` and `description`, in menu order. A configured list replaces the default one. |
| `zico.ui.trace-types` | 14 types, below | Trace Types by name: `component` (value of the Span attribute `component` that selects the type), `render` (list of attributes, comma-separated in a property: the first one the Span has is shown as its description; a single value binds as a one-element list and a configured list replaces the default one) and `icon`. Entries merge with the defaults field by field; new names are added. |

The default `zico.ui` settings:

```yaml
zico:
  ui:
    page-size: 50
    filter-defs:
      - { attr: component, description: Component }
      - { attr: local.service, description: Service }
    trace-types:
      http:        { component: http,        render: [url.path, url.full, app.operation],                                    icon: http }
      db:          { component: db,          render: [db.query.text, db.operation.name, code.function.name, app.operation],  icon: db }
      messaging:   { component: messaging,   render: [messaging.destination.name, messaging.operation.name, app.operation],  icon: messaging }
      rpc:         { component: rpc,         render: [rpc.method, rpc.service, app.operation],                               icon: rpc }
      graphql:     { component: graphql,     render: [graphql.operation.name, graphql.operation.type, app.operation],        icon: graphql }
      websocket:   { component: websocket,   render: [url.path, messaging.destination.name, app.operation],                  icon: websocket }
      job:         { component: job,         render: [job.step.name, job.name, app.operation],                               icon: job }
      async:       { component: async,       render: [code.function.name, app.operation],                                    icon: async }
      integration: { component: integration, render: [integration.endpoint, integration.route, app.operation],               icon: integration }
      mail:        { component: mail,        render: [mail.operation, app.operation],                                        icon: mail }
      startup:     { component: startup,     render: [service.name, app.operation],                                          icon: startup }
      spring:      { component: spring,      render: [code.function.name, app.operation],                                    icon: spring }
      breaker:     { component: breaker,     render: [breaker.name, app.operation],                                          icon: breaker }
      app:         { component: app,         render: [app.operation, code.function.name],                                    icon: app }
```

A Span's description is the first attribute of `render` that the Span has, for the first Trace Type whose `component`
equals the Span's `component` attribute; without one `class.method()`, else the attribute `call.method`, else
`TRACE@(<time>)`. Every default type but `app` has `app.operation` as its last choice, so that a Span that has none of the
attributes of its type, such as one of `@Trace(type = "job")`, shows its operation name; a configured `render` replaces
that choice too. The old types `amqp`, `jms` and `ejb` (and `rest`, `soap`, `camel`) are not defaults any more: Spans
that still carry them keep the default icon.

Standard Spring Boot keys that apply as well:

- `server.port` — listening port (default `8640`).
- `server.ssl.*` or SSL bundles (`spring.ssl.bundle.*`) — TLS for agents and the console.
- `management.*` — actuator endpoints (`health` and `prometheus` are exposed).

## Security

zico uses Spring Security with three separate parts:

- `/agent/**` (agents) is open: no login and no CSRF token.
- `/api/**` (JSON API) takes HTTP Basic with local users and keeps no session. `/api/admin/**` needs `ADMIN`.
- Everything else is the web console, behind a login. `/actuator/health` and `/actuator/prometheus` stay open;
  other actuator endpoints need `ADMIN`.

**Local Mode** (no OAuth2 registration configured): the console has its own login page for the local users.
**SSO Mode** (one OAuth2 registration configured): console users sign in with an identity provider; see
[SSO Mode](#sso-mode).

Local users come from `zico.security.users`. Passwords are bcrypt hashes with the `{bcrypt}` prefix; any other
form, an empty or repeated username or an unknown role stops zico at startup with a message naming the user.
Roles are `USER` (read the console and the API) and `ADMIN` (also admin actions); `ADMIN` implies `USER`.

```yaml
zico:
  security:
    users:
      - username: alice
        password: "{bcrypt}$2y$10$...."
        roles: [ADMIN]
      - username: bob
        password: "{bcrypt}$2y$10$...."   # roles default to [USER]
```

A bcrypt hash can be made with `java -jar zico.jar passwd` (see [Command line](#command-line)), or with `htpasswd -bnBC 10 "" 'secret' | tr -d ':\n'` (Apache tools); `$2y$` hashes are
accepted.

**First start:** with no `zico.security.users` in Local Mode, zico creates the local user `admin` (role `ADMIN`) with
a random password and logs it once at WARN:

```
No zico.security.users configured: generated local user 'admin' (ADMIN) with password <password>; set zico.security.users to replace it.
```

The password is new on every such start. Configure at least one user to replace it.

`zico.security.enabled: false` turns all of this off: no login, no CSRF, every request permitted. Use it only for
development and tests.

### SSO Mode

With an OAuth2/OIDC registration under the standard `spring.security.oauth2.client.*` keys, the console signs users
in through that identity provider instead of the login page: an unauthenticated browser goes straight to the
provider (`/oauth2/authorization/<registration-id>`). Exactly one registration is supported; with more, zico stops at
startup. Local users (`zico.security.users`) still work for HTTP Basic on `/api/**`, not for the console.

Register zico at the provider with the redirect URI

```
{baseUrl}/login/oauth2/code/{registrationId}
```

for example `https://zico.example.com/login/oauth2/code/google`. Behind a reverse proxy, set
`server.forward-headers-strategy: framework` so that `{baseUrl}` is the public URL (the proxy must send
`X-Forwarded-Proto`/`X-Forwarded-Host`).

Pick one of the following (the registration id is your choice except for `github` and `google`, which bring Spring's
provider defaults):

```yaml
# GitHub (OAuth2, not OIDC): rules can match only `logins`
spring.security.oauth2.client.registration:
  github: { client-id: "...", client-secret: "..." }
```

```yaml
# Google (OIDC)
spring.security.oauth2.client.registration:
  google: { client-id: "...", client-secret: "...", scope: [openid, profile, email] }
```

```yaml
# Microsoft Entra ID, single tenant (OIDC)
spring.security.oauth2.client:
  registration:
    entra: { client-id: "...", client-secret: "...", scope: [openid, profile, email] }
  provider:
    entra: { issuer-uri: "https://login.microsoftonline.com/<tenant-id>/v2.0" }
```

```yaml
# GitLab, gitlab.com or self-hosted (OIDC)
spring.security.oauth2.client:
  registration:
    gitlab: { client-id: "...", client-secret: "...", scope: [openid, profile, email] }
  provider:
    gitlab: { issuer-uri: "https://gitlab.com" }    # or the base URL of your GitLab
```

```yaml
# Any other OIDC provider (Keycloak, Okta, Authentik, ...)
spring.security.oauth2.client:
  registration:
    corp: { client-id: "...", client-secret: "...", scope: [openid, profile, email] }
  provider:
    corp: { issuer-uri: "https://sso.example.com/realms/main" }
```

**Roles** come from `zico.security.oauth2.rules`. A rule grants `role` (`USER` or `ADMIN`) when every condition it
sets matches; a list condition matches when any of its values does. The highest role among the matching rules wins;
a user matching none gets `zico.security.oauth2.default-role` (`NONE` by default: a "no access" page with a sign-out
button). A rule needs at least one condition, else zico stops at startup naming the rule (`rules[i]`).
A rule with only `registration`, or a `default-role` other than `NONE`, admits every account the provider authenticates: use them only with a provider that serves a single organisation.

| Condition | Matches | Compared |
|---|---|---|
| `registration` | the registration id (a rule for another id only logs a warning) | exactly |
| `emails` | the user's email, only if the provider says it is verified (`email_verified: true`, OIDC only) | ignoring case |
| `email-domains` | the domain of that verified email (`example.com` does not match `dev.example.com`) | ignoring case |
| `logins` | OIDC `preferred_username`; for non-OIDC providers (GitHub) the `login` attribute | ignoring case |
| `groups` | a value of the claim named by `zico.security.oauth2.groups-claim` (default `groups`, OIDC only) | exactly |

```yaml
zico:
  security:
    oauth2:
      default-role: NONE
      groups-claim: groups
      rules:
        - { role: ADMIN, groups: [zico-admins] }
        - { role: USER, email-domains: [example.com] }
        - { role: ADMIN, registration: github, logins: [octocat] }
```

Provider notes:

- **GitHub** is OAuth2, not OIDC: only `logins` (the GitHub username) can match; emails may be private or
  unverified and organisations/teams are not looked up.
- **Google** sends `email_verified`, so `emails` and `email-domains` work; there are no groups.
- **Microsoft Entra ID**: single tenant only (a multi-tenant `common` issuer fails issuer validation). Entra sends no
  `email_verified`, so emails never match: use `logins` (the UPN, as `preferred_username`) or `groups`, which
  carry group object ids once the groups claim is enabled in the app registration's token configuration.
- **GitLab** (gitlab.com or self-hosted) sends a `groups` claim in userinfo with the `openid` scope.

**Sign-out** (`POST /logout`) ends the zico session and, for OIDC providers that announce an
`end_session_endpoint`, the provider session too, which then returns to `/signed-out`. Otherwise (GitHub, Google)
zico shows `/signed-out` directly: the provider session stays, and "Sign in again" may sign in without a prompt.

## Elasticsearch

With `zico.store.type: elastic`, zico keeps Spans in Elasticsearch 8.x or 9.x (a basic license is enough;
OpenSearch and Elasticsearch 7 stop zico at startup). zico creates its indexes itself: `<index-prefix>-spans-000001`
and on, one active at a time. When the active index grows over `index-size`, zico creates the next one, and deletes
the oldest ones while more than `index-count` exist. Searches cover all of `<index-prefix>-spans-*`. Indexes of the
old Clojure zico (`<name>_%06x`) are neither read nor touched.

Elasticsearch must be reachable when zico starts; afterwards, Spans that cannot be written (Elasticsearch down after
3 retries, or the writer queue full) are dropped and logged as warnings. `POST /api/admin/rotate` starts a new index
at once.

**Access.** Give zico a role with these privileges, and a user or an API key with that role
(`monitor` on the cluster is needed for the version check, `GET /`):

```sh
curl -u elastic -X POST 'https://es.example.com:9200/_security/role/zico' -H 'Content-Type: application/json' -d '{
  "cluster": ["monitor"],
  "indices": [{
    "names": ["zico-spans-*"],
    "privileges": ["create_index", "delete_index", "write", "read", "monitor", "manage"]
  }]
}'

# either a user ...
curl -u elastic -X POST 'https://es.example.com:9200/_security/user/zico' -H 'Content-Type: application/json' -d '{
  "password": "change-me", "roles": ["zico"]
}'

# ... or an API key; zico.store.elastic.api-key takes the "encoded" value of the reply
curl -u elastic -X POST 'https://es.example.com:9200/_security/api_key' -H 'Content-Type: application/json' -d '{
  "name": "zico", "role_descriptors": {"zico": {
    "cluster": ["monitor"],
    "indices": [{"names": ["zico-spans-*"],
                 "privileges": ["create_index", "delete_index", "write", "read", "monitor", "manage"]}]}}
}'
```

Use your `index-prefix` instead of `zico` in the index names.

**TLS.** Elasticsearch 8+ uses HTTPS with its own CA by default. Trust that CA through a Spring Boot SSL bundle
(a PEM file here; JKS/PKCS12 bundles under `spring.ssl.bundle.jks` work as well):

```yaml
spring:
  ssl:
    bundle:
      pem:
        elastic:
          truststore:
            certificate: file:/etc/zico/elastic-ca.crt   # e.g. config/certs/http_ca.crt of Elasticsearch

zico:
  store:
    type: elastic
    elastic:
      url: https://es.example.com:9200
      username: zico
      password: change-me
      ssl-bundle: elastic
```

`insecure: true` skips certificate checks instead; use it only for testing.

**Limitations.** Attribute values longer than 8191 characters are stored but not matched by attribute filters.
Text search folds case the Elasticsearch way, which differs from Java's lower-casing only for a few non-ASCII
characters. Pages beyond the first 10,000 matching Spans come back empty.

## JSON API

For scripts and agents; JSON only, HTTP Basic with a local user (see [Security](#security)):

```sh
curl -u alice:secret 'http://localhost:8640/api/spans?err=1&min=500ms'
```

| Request | Response |
|---|---|
| `GET /api/spans?<query>` | `{"spans":[S…],"offset":n,"limit":n,"more":bool}`, newest first; `more` = further matches after this page. |
| `GET /api/traces/{traceId}` | Span tree of a Trace (at most 1024 Spans): `{"traceId","spanCount","services":[…],"truncated":bool,"roots":[S + "children":[…]]}`. Spans whose parent is missing are extra roots. |
| `GET /api/traces/{traceId}/spans/{spanId}` | One Span: S plus `exception` (`{class,message,stack,cause}` or `null`). |
| `GET /api/traces/{traceId}/spans/{spanId}/tree` | Its Call Tree: nodes `{method,durationNs,offsetNs,error,attrs,exception,children}`. |
| `GET /api/traces/{traceId}/spans/{spanId}/stats` | Its Method Stats: `[{method,calls,errors,totalNs,minNs,maxNs,avgNs}]`, by `totalNs` descending. |
| `GET /api/attrs` | All attribute names, sorted. |
| `GET /api/attrs/{key}/values?limit=N` | Distinct values of one attribute, sorted; `limit` 1–10000, default 100. |
| `GET /api/config/ui` | `{"pageSize","filterDefs":[{attr,description}],"traceTypes":{name:{component,render:[attr…],icon}}}` (`zico.ui.*`). |
| `POST /api/admin/rotate` | `ADMIN` only: starts a new Store segment, `{"rotated":true}`; 409 when the Store has no segments (memory). |

S is a Span: `traceId`, `spanId`, `parentId` (16 hex digits; `parentId` is `null` for a Root Span), `ts` (ISO-8601
UTC, ms) and `tsMillis`, `durationNs`, `duration` (readable), `icon`, `component`, `service` (attribute
`local.service`), `description`, `calls`, `recs`, `errors`, `error`, `klass`, `method`, `attrs`, and `traceSpans`
(number of Spans of its Trace for a Root Span of a distributed Trace, else 0).

Query parameters of `/api/spans` (the console uses the same query string):

| Parameter | Filter | Format |
|---|---|---|
| `trace` | Trace ID | 16 or 32 hex digits |
| `span` | Span ID | 1–16 hex digits |
| `roots=1` | Root Spans only | `1` |
| `err=1` | Spans in error only | `1` |
| `min` | minimum duration | integer and unit `us`, `ms`, `s`, `m`, `h` or `d`, e.g. `500ms` |
| `since` | from now minus this, e.g. `1h` | as `min`, greater than 0; not together with `from`/`to` |
| `from`, `to` | time range, `from` inclusive, `to` exclusive | ISO-8601, e.g. `2026-12-17T14:00:00Z` or `2026-12-17T15:00:00+01:00` |
| `q` | text in class/method name or in any attribute key or value (case-insensitive) | any text |
| `a.<key>=<value>` | attribute equality, e.g. `a.local.service=backend` | any text |
| `limit` | page size | 1–1000, default `zico.ui.page-size` |
| `offset` | Spans to skip | integer ≥ 0, default 0 |

Empty values count as absent, unknown parameters are ignored, and a repeated parameter takes its last value.
Path IDs use the formats of `trace` and `span`.

Errors are `application/problem+json` (RFC 9457) with `status` and `detail`: 400 for an invalid parameter
(`{"status":400,"detail":"min: invalid duration 'x'",…}`), 404 for an unknown Trace or Span, 409 as above; 401
without valid credentials, 403 without the needed role.

The answers have no depth limit, so a deep Call Tree is served whole; JSON readers often have a nesting limit of their
own.

Every request is timed in `zico_user_seconds{channel="api",action=…}` (`search`, `trace`, `span`, `tree`,
`stats`, `attrs`, `attr-values`, `config`, `rotate`) on `/actuator/prometheus`.

## Sample `application.yml`

```yaml
server:
  port: 8640

zico:
  store:
    type: memory
    memory:
      max-size: 256MB
    # files:                # with type: files
    #   dir: data/spans
    #   segment-size: 64MB
    #   compress: none        # or gzip
    #   max-size: 1GB
    #   max-age: 30d          # unset = no age limit
    # elastic:              # with type: elastic, see "Elasticsearch"
    #   url: https://es.example.com:9200
    #   username: zico
    #   password: change-me   # or api-key: <encoded key>
    #   ssl-bundle: elastic   # a spring.ssl.bundle.* name
    #   index-prefix: zico
    #   index-size: 16GB
    #   index-count: 16
  collector:
    session-timeout: 15m
    max-body-size: 16MB
  dump:
    enabled: false
    path: log/agent-dump.jsonl

management:
  endpoints:
    web:
      exposure:
        include: health,prometheus
```

## Sample systemd unit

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

## License

GNU General Public License v3.0, see [COPYING](../COPYING).
