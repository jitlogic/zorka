# Embedded zico and the shared console

Status: **accepted by the user (Round 3, 2026-12-26)**, with choices 17 to 22 confirmed in Rounds 4 and 5 of the same day. No
question is open. Nothing is implemented yet. What the user has confirmed is in [Choices of the user](#choices-of-the-user).

Covers how the console of zico becomes a module that `zico-app` and Embedded zico share, how a servlet application on Spring
Boot 3.5 to 4.2 shows its own traces at `/zico/`, who may open it, and how the traces get there. The Bridge, the start of the
Agent and the packaging are described in [spring-embed-agent.md](spring-embed-agent.md) ("Agent design" below) and not repeated
here.

"Run" marks what an experiment showed, on Boot 3.5.16 (Security 6.5.11, JDK 17) and 4.2.1 (Security 7.2.1, JDK 25) unless named
otherwise. "Read" is taken from the sources of the class named. E1 to E12 are the experiments; their programs and results are in
the Issue `009-SPRING-EMBED/DESIGN-ZICO` under `research/`. What was neither run nor read is called "not proven", with the test
that has to prove it.

| Point of the Spec | § | | Point of the Spec | § |
|---|---|---|---|---|
| 1 Module cut | 2 | | 9 Agent to Store | 7 |
| 2 Request handling | 3 | | 10 Classes of zorka-common | 2 |
| 3 What the console offers | 3 | | 11 Life cycle | 8 |
| 4 Mount path | 4 | | 12 Two outputs | 7 |
| 5 Coexistence | 2, 5 | | 13 Memory limit | 8 |
| 6 Mode `basic` | 6 | | 14 Own requests | 5 |
| 7 Mode `application` | 6 | | 15 Switches | 9 |
| 8 CSRF and headers | 6 | | | |

## WebFlux: out of scope

Embedded zico as designed here runs in servlet applications with Spring MVC only. This design contains no WebFlux code, no
WebFlux dependency and no step for it. In a WebFlux application Embedded zico stays off and says so in the log (§ 9).

It is mentioned for one reason: the optional Issue `ZICO-WEBFLUX` may add an adapter later, and nothing waits for it. So that it
would not have to rebuild the console, there is **one constraint: the request handling of the console does not use the servlet
API** (§ 3). The constraint costs nothing extra, because the console has to be free of Spring and servlet types anyway, to serve
both `zico-app` and applications on Framework 6.2 and 7. If `ZICO-WEBFLUX` is never done, nothing here is wasted. How such an
adapter works is left to that Issue.

## 1. Overview

Modules, with what each depends on:

```
 backend/  (zico, Boot 4.2)                            spring/  (application, Boot 3.5 to 4.2)

 zico-app  Java 21                                     zorka-spring-zico  Java 17
   Spring MVC controllers, security,                     filters, access modes, Store with its limit,
   agent endpoint, other Stores, CLI                     receiver of traces
        |                                                    |  packs and relocates what is below it
        +------------------+             +-------------------+
                           v             v
                     zico-console  Java 17, no Spring, no servlet API
                       pages, JSON API, templates, CSS, JS, htmx
                           |             |
                           v             v
                    zico-collector   jte-runtime
                     Java 17
                           |
                           v
                    zorka-common (20 classes)
```

The way of one trace:

```
 Probe -> tracer -> LTraceOutput (own thread) -> BridgeTraceTransport            Agent, bootstrap loader
                                                        |
                                                        v  service "traces": JDK types only
                                              TraceReceiver                      application, zorka-spring-zico
                                                        |  same thread
                                                        v
                                              AgentSessions -> MemoryStore
                                                                   ^
 browser -> filter for /zico/ -> access check -> Console ----------+
```

There is no network, no agent endpoint and no thread of Embedded zico's own.

## 2. Modules

### Cut

**Choice.**

| Module | Java | Content | Depends on |
|---|---|---|---|
| `backend/zico-collector` | 17 (now 21) | as today, and `MemoryStore.addAll` (§ 7) | `zorka-common`, slf4j |
| new `backend/zico-console` | 17 | the console: requests in, responses out; pages, JSON API, templates, static files | `zico-collector`, `jte-runtime` |
| `backend/zico-app` | 21 | thin controllers, sign-in pages, security, agent endpoint, Store selection, command line | `zico-console`, Boot 4.2 |
| new `spring/zorka-spring-zico` | 17 | servlet adapter, access modes, Store and limit, receiver of traces | `zico-console` (packed), Starter; Boot 3.5.16, Security 6.5 and Micrometer to compile only |

- `zico-console` contains no reference to Spring, `jakarta.servlet` or a JSON library. A Maven enforcer rule like the one of
  `zico-collector` keeps it so.
- `zorka-spring-zico` is compiled against the oldest supported line. Classes that moved between 3.5 and 4.x are not linked to (§
  5).
- `java.version` in `backend/pom.xml` stays 21. The two modules set `maven.compiler.release` to 17.

**Reason.** The same console must run on Framework 6.2 and 7, and beside any JSON library or none. A module that knows none of
them has no variants. The collector compiles unchanged with `--release 17` (run).

**Rejected.** Shared `@Controller` classes: they use the view resolver, message converters and advice of the application.
Copying the console: two consoles that drift apart.

### Relocation and jte

**Choice.** `zorka-spring-zico` is one shaded jar. It contains the collector and the console under their own names, and two
relocated libraries:

| Library | Package in the jar |
|---|---|
| `com.jitlogic.zorka.common` | `com.jitlogic.zico.embedded.common` |
| `gg.jte` | `com.jitlogic.zico.embedded.jte` |

- Only the 20 classes of zorka-common that the collector uses are packed (run: 37 kB).
- Both target packages are below `com.jitlogic.zico`, so the tracer's exclusion of `com.jitlogic.zico.**` (Agent design, § 3)
  covers them. None is in a package that the packaging library refuses.
- The precompiled templates of the console are in the package `com.jitlogic.zico.console.tpl` instead of jte's default
  `gg.jte.generated.precompiled`.
- jte's licence and htmx's licence go into `META-INF/licenses/` of the jar. The POM files of packed libraries are left out.
- slf4j is the application's own; every Boot application has it.

**Reason.** The Agent on the bootstrap path has its own `com.jitlogic.zorka.common`, possibly of another version, and it always
wins over a class of the same name (Agent design, § 2). jte has the same problem with an application that uses jte itself: its
version would run our templates. Run (E5): precompiled templates work with the relocated runtime on Java 17, also with
jte-runtime 3.1.16 first on the class path. So no library is added to the application's class path at all; the jte runtime is
the only third-party library inside the jar.

**Rejected.** jte as an ordinary dependency: version conflicts as above. An own class loader for Embedded zico: a second way to
leak the application's loader after a DevTools restart, and nothing it solves that relocation does not.

### Sign-in pages of zico-app

**Choice.** `login`, `no-access` and `signed-out` stay in `zico-app`, but contain only the body of the page. Java code puts the
rendered body into the layout: `Console.layout(title, bodyHtml, headHtml)`. `csrfMeta.jte` stays in `zico-app` too, and its
result is passed as `headHtml`.

**Reason.** jte checks calls between templates while compiling. A template of `zico-app` cannot call a precompiled `layout.jte`
of another module: "layout.jte not found" (run, E2). A body put into the layout by Java works (run, E2).

**Rejected.** Moving these pages into the console: they would be shipped with every application, which never shows them.

### Settings of the console

**Choice.** `UiProperties` becomes the plain record `UiSettings` in `zico-console`, without `@ConfigurationProperties`. Both
applications bind it in a bean method with `Binder.get(environment).bindOrCreate("zico.ui", UiSettings.class)`. The metadata for
IDEs is written by hand in `META-INF/additional-spring-configuration-metadata.json` of both; a test compares its names and
defaults with the record.

**Reason.** Run (E1), equal on 3.5.16 and 4.2.1: defaults, a list of a later profile replaces the earlier one, maps are merged
with the built-in Trace Types, comma lists, and Boot's usual message for wrong values.

**Rejected.** Spring annotations in the console: against its purpose. A second record per application: names and defaults twice.

### Where each file goes

"Console" is `zico-console`, package `com.jitlogic.zico.console`. "Stays" is `zico-app`.

| Package | Class | Goes to |
|---|---|---|
| `ui` | `CallTreeRows`, `ConsoleView`, `DetailView`, `ExceptionView`, `FilterBar` | console |
| | `ConsoleUrls` | console; takes the link root (§ 4) |
| | `StoreStatusText` | console; the number of Agent Sessions is optional |
| | `ConsoleController`, `DetailController` | split: logic to the console, thin controllers stay |
| `web` | `Durations`, `InvalidQueryParamException`, `SpanView`, `TraceSpans` | console |
| | `SpanQueryParams` | console; `MultiValueMap` becomes `Map<String, List<String>>`, `UriUtils` a small encoder of its own with the same output |
| | `SpanViews` | console; no `@Component` |
| | `UiProperties` | console, as `UiSettings` |
| | `UserTimer`, `WebConfig` | stay; `WebConfig` creates the `Console` and maps the static files |
| `api` | `ApiJson`, `NotFoundException` | console |
| | `SpanApiController`, `StoreApiController` | split: reading requests to the console, thin controllers stay; `rotate` stays whole |
| | `ApiExceptionHandler`, `RotateUnsupportedException` | stay, for `rotate`; the 400 and 404 answers are made by the console |
| `security` | `ConditionalOnSecurityMode`, `CsrfMeta`, `HtmxAwareEntryPoint`, `HtmxSkippingRequestCache`, `LocalUiLogin`, `LocalUsers`, `LoginController`, `OnSecurityModeCondition`, `SecurityMode`, `UiLogin`, `UserNames`, `ZicoSecurityProperties` | stay |
| | `SecurityConfig` | stays; in the list of open paths `/zico/js/htmx.min.js` replaces `/webjars/**` |
| `security/sso` | `RoleRules`, `SsoConfiguration`, `SsoPagesController`, `SsoUiLogin` | stay |
| `store` | `SessionExpiry`, `StoreWiring`, `ZicoCollectorProperties`, `ZicoStoreProperties`, `package-info` | stay |

| Template | Goes to |
|---|---|
| `layout`, `icon`, `console`, `console/{filterBar, header, navLink, rows}`, `detail/{attrs, exception, pane, span, stats, trace, tree}` | console |
| `csrfMeta` | stays; its script becomes `js/csrf.js` |
| `login`, `no-access`, `signed-out` | stay, body only |

| Static file | Goes to |
|---|---|
| `css/zico.css`, `js/theme.js`, `js/zico.js` | console, `com/jitlogic/zico/console/static/` |
| `htmx.min.js` with its licence | console, copied by the build from the webjar into the same place as `js/htmx.min.js` |
| `js/csrf.js` (new) | `zico-app` |

`zico-app` serves the files of the console with resource handlers. `/css/zico.css`, `/js/zico.js` and `/js/theme.js` keep their
URLs.

**htmx is at `/zico/js/htmx.min.js` in both applications** (choice 13 of the user). The old URL
`/webjars/htmx.org/dist/htmx.min.js` goes away, because the Spec of `ZICO` removes the webjar at run time. Only zico's own pages
use it.

| | How |
|---|---|
| Embedded zico | nothing to do: all its files are below `/zico/` already, after the context path and servlet path of the application |
| `zico-app` | a second resource handler for this one URL, and its entry in the list of open paths, as the sign-in pages load it too |

So nothing is added outside `/zico/`, neither to the application's URLs nor to those of zico. **Rejected**: moving zico's other
files below `/zico/` as well. It would change URLs that `ZICO` promises to keep.

**Changes in** `backend/pom.xml`, the packages above, `ZicoApplicationTest`, `ExternalUrlsTest`, `NoExternalUrlsTest`,
`ConsolePageTest` (the URL of htmx).

## 3. Request handling

### Interface

**Choice.**

```java
public final class Console {
    public Console(TraceStore store, Clock clock, UiSettings ui, String linkRoot, String htmxUrl);

    /** Never null; 404 for an unknown path, 405 for another method than GET and HEAD. */
    public ConsoleResponse handle(ConsoleRequest request);

    public String layout(String title, String bodyHtml, String headHtml);
}

public record ConsoleRequest(
        String method,
        String path,                            // below the mount, decoded, "" for the start page
        Map<String, List<String>> query,        // decoded
        String ifNoneMatch,
        Page page) {

    /** What the application around the console adds to a full page; every part may be null. */
    public record Page(User user, Integer sessions, String headHtml, String notice) { }
}

public interface ConsoleResponse {
    int status();
    String action();                            // "ui-page", "search", ...: label for zico-app's timer
    Map<String, String> headers();
    void writeTo(OutputStream out) throws IOException;
}
```

- `handle` searches the Store and builds the view. `writeTo` renders. Both run on the caller's thread and may block.
- An exception from `handle` is a bug, not a wrong request: wrong parameters give a 400 page or `problem+json`, as today. The
  adapter logs it and answers 500 with a short text of its own, never with the error page of the application.

| Adapter | Work |
|---|---|
| `zico-app` | one thin method per URL with the same mappings as today, so that 404, 405 and 406 stay Spring's; takes the time with `UserTimer` under `action()` |
| `zorka-spring-zico` | one servlet filter (§ 4) |

**Reason.** One narrow entry hides searching, views, templates and JSON. Only JDK types and the records above cross it, no
servlet type and none of a framework. So versions of Framework and Servlet do not matter, tests need no server, and an adapter
for another kind of server needs no change here.

**Rejected.** Returning the body as `byte[]`: a page with 20,000 rows of a Call Tree would be in memory twice.

### What Embedded zico offers

| Path below `/zico/` | Content |
|---|---|
| (empty), `ui/spans`, `ui/detail/<traceId>/<spanId>` | pages and fragments, as in zico |
| `css/zico.css`, `js/zico.js`, `js/theme.js`, `js/htmx.min.js` | static files; a fixed list, so no path can lead anywhere else |
| `guide` | how to open the console with Spring Security; only in Embedded zico, made by its adapter (§ 9, Guide page) |
| `api/spans`, `api/traces/<traceId>`, `api/traces/<traceId>/spans/<spanId>`, the same with `/tree` and `/stats`, `api/attrs`, `api/attrs/<key>/values`, `api/config/ui` | JSON API, reading only, with the same answers as zico |

- No `POST`: `api/admin/rotate` has no meaning for a Memory Store.
- No user menu, no number of sessions (always one) and no `UserTimer`, which would need the application's `MeterRegistry`.
- A line under the header shows the notice of § 9 when there is one.

**Reason** for the JSON API (choice 6): scripts, tests and coding agents read traces without parsing HTML. They can use an API
key (§ 6, API key).

### JSON

**Choice.** The console writes JSON itself, for both applications: one class for maps, lists, strings, numbers, booleans and
null, which keeps its position on a stack of its own instead of calling itself.

**Reason.** The application may have Jackson 2, 3, both or none. A second way in `zico-app` would have to give the same answers
for ever. Without recursion a deep Call Tree cannot overflow a thread's stack, so
`spring.jackson.factory.constraints.write.max-nesting-depth` in `application.yml` is no longer needed; today it stops at 500
levels.

**Rejected.** Spring's converter in `zico-app` and a writer only in Embedded zico: two code paths. `JSONWriter` of zorka-common:
not one of the parts that zico may use, it inspects beans, and it writes `null` for values it takes for cycles.

A test in `zico-app` compares the new answers, `problem+json` included, with recorded ones of today, field by field.

## 4. Mount path and links

### Path

**Choice.** `<context path><spring.mvc.servlet.path>/zico/`. The name `zico` is fixed (choice 9). `/zico` answers 302 with
`Location: zico/`.

Embedded zico is a **filter**, registered with `FilterRegistrationBean` for `<servlet path>/zico` and `<servlet path>/zico/*`.

**Reason.**

- A second servlet can break the application. With `spring.mvc.servlet.path=/app` and `requestMatchers("/…")` in its security,
  the application starts on 3.5.16, but **every** request gets 500: "This method cannot decide whether these patterns are Spring
  MVC patterns or not" (run, E4; `AbstractRequestMatcherRegistry.resolve` in 6.5.11, gone in 7.2.1). With filters only it works.
- The mount is below the servlet path, because Tomcat answers 404 before any filter when no servlet is mapped to a path, and
  Boot registers no default servlet (read: `StandardContextValve` 10.1.55).
- Run (E4), equal on both lines: root, context path, servlet path and both together, on Tomcat and Jetty, with and without
  Spring Security.
- The servlet path comes from the property, not from the bean of the `DispatcherServlet`, because the Starter needs the same
  value for `ownPaths` before any bean exists. An application that maps its `DispatcherServlet` itself, without the property,
  must set the property too (limit for the guide).

**Rejected.** A configurable path: every example, message and security rule would have to be read with another name in mind, and
the Starter, the filters and the application's own chain would have to agree on it.

**Management port.** The console is never on a separate management port: its context looks for filters only among its own beans
(read: `ServletContextInitializerBeans` calls `getBeanNamesForType(type, true, false)`;
`ServletManagementChildContextConfiguration` copies only `springSecurityFilterChain`). Run (E4): not served there.

### Links

**Choice.** Every link in templates and view records starts with `linkRoot`: the list is the link root itself, with filters or
a selection `linkRoot + "?…"`, fragments are `linkRoot + "ui/…"`, and CSS, scripts, `logout` and the path of the JSON API are
`linkRoot` and their path. `ConsoleUrls`, an object with the link root, makes them all. `zico-app` passes `/`, Embedded zico `./`.
The URL of htmx is a parameter of its own, as it differs in `zico-app`: `/zico/js/htmx.min.js` there, `./js/htmx.min.js` in
Embedded zico. In `js/zico.js` the selector `form[action="/"]` becomes `form[data-query]`; the two forms of the
filters carry that attribute, the sign-out form does not.

**Reason.** Every full page is at the mount root, and htmx resolves the URLs of a fragment against the page. So `./` needs to
know neither context path, servlet path nor `X-Forwarded-Prefix`. Run (E3, Chrome): behind a proxy that mounts the console
elsewhere and does not say so, these work: list, paging, filters, search, back and forward, tabs, opening a Span from the URL.
No request left the mount except the browser's own `/favicon.ico`. With `/`, the tests of `zico-app` needed no change to any
URL: of 475, three failed, all on inline styles and scripts that § 6 replaces. That run still had the old URL of htmx; its new
one changes the tests named in § 2.

**Rejected.** `./` in `zico-app` too: `/no-access` is shown at whatever URL was refused, which may be deeper, so relative links
would break there. A base path computed for each request: wrong behind a proxy that sends no header.

**Changes in** `Console`, `ConsoleUrls`, `TracePages`, `DetailPane`, `FilterBar`, `layout`, `console`, `header`, `filterBar`,
`rows`, `js/zico.js`.

## 5. Coexistence with the application

### Beans

**Choice.** Two auto-configurations, both only with `zico.enabled=true`. `ZicoAutoConfiguration` is active in a servlet web
application that has Spring MVC. Its beans have types of our own package:

| Bean | Holds |
|---|---|
| `EmbeddedZico` | `ZicoProperties` (§ 9), Store, `Clock`, `AgentSessions`, `Console`, receiver of traces. None of them is a bean of its own |
| `FilterRegistrationBean` × 1 or 2 | the filters of § 6 |
| an `ObservationPredicate` | only with Micrometer Observation on the class path and mode `application` |

- No bean of type `Clock`, `TraceStore`, `TaskScheduler`, `ViewResolver`, `HttpMessageConverter` or `SecurityFilterChain`, no
  controller and no advice. The collector removes expired sessions by itself while it receives (read:
  `AgentSessions.sweepIfDue`).
- Static files are read from our package, so `spring.web.resources.add-mappings=false` has no effect on them, and the
  application neither serves nor hides them.
- `FilterRegistrationBean`, `FailureAnalyzer` and `ConditionalOnWebApplication` have the same names in 3.5.16 and 4.2.1 (read).
  `WebServerApplicationContext`, which knows the web server's port, moved from `org.springframework.boot.web.context` to
  `org.springframework.boot.web.server.context` (read), so the port is taken from the property `local.server.port`. It is read
  **when a message with a URL is written**, not earlier: the property is set when the web server has started, so it is there for
  the first request too (read: `ServerPortInfoApplicationContextInitializer`). Without a value the message has only the path.

`ZicoUnavailableAutoConfiguration` writes the `WARN` for applications where the first one is not active: no web server, WebFlux,
or servlets without Spring MVC. It runs after the first one, with
`@ConditionalOnMissingBean(type = "com.jitlogic.zico.embedded.EmbeddedZico")`. It refers to no servlet class, so it also loads
without `jakarta.servlet` on the class path.

**Reason.** Boot and many libraries back off or change when they find a bean of a common type.

### Own requests

**Choice.**

| Who would record `/zico/**` | How it is prevented |
|---|---|
| Zorka's HTTP Probes, Spans and metrics | `ownPaths` of the start request (Agent design, § 5), with context path and servlet path |
| Zorka's tracer in the classes of the console | the fixed exclusion `com.jitlogic.zico.**` (Agent design, § 3) |
| Spring's observations, whenever zico's own filter answers | the filter is in front of the one that starts them |
| Spring's observations, when the application's security decides (§ 6) | the front filter sets a flag of the thread around the rest of the filter chain; an `ObservationPredicate` bean refuses every observation while it is set |

**Reason.** `ServerHttpObservationFilter` has the order `HIGHEST_PRECEDENCE + 1` (read: `WebMvcObservationAutoConfiguration` in
3.5.16 and 4.2.1), ours `HIGHEST_PRECEDENCE`. Run (E6), equal on both lines: in mode `basic` a console request leaves no
observation. With a chain of the application it leaves `http.server.requests` and those of Spring Security, and none with the
predicate. Other paths are unchanged.

The predicate is a bean of `spring/`, on the application's side. The rule that the Agent never touches the application's
`ObservationRegistry` is kept. The rule that only the Spring Adapter may use Micrometer needs one addition, as Embedded zico is
a module of its own beside the Adapter (§ 10, Review Checklist).

**Rejected.** A predicate that compares the path: it would have to know the context type of every observation that can start
inside the request. The flag covers them all.

## 6. Access

### The two modes

**Mode `basic`** (default, choice 1). One filter in front of all others checks name and password and answers. The request never
reaches the filters or the security of the application.

**Mode `application`** (choice 2). The application's Spring Security decides, **as soon as it has a chain of its own for the
console**. Until then HTTP Basic stays, exactly as in `basic`. Two filters:

```
 request -> front filter --- api/... with a valid API key ---> console answers
                 |
                 +---------- no dedicated chain ---> HTTP Basic, console answers
                 |
                 +---------- dedicated chain ------> filters of the application, Spring Security
                                                          |  allowed
                                                          v
                                                     rear filter, console answers
```

**Reason.** `basic` is one implementation for applications with and without Spring Security. A `SecurityFilterChain` bean of
ours would switch off Boot's default protection of the whole application (read: `DefaultWebSecurityCondition` has
`@ConditionalOnMissingBean(SecurityFilterChain.class)`), and a catch-all chain of the application ordered before ours stops the
start (read: `WebSecurityFilterChainValidator` in 6.5.11 and 7.2.1). In `application`, a developer who sets the mode and forgets
the chain gets a protected console and a warning with instructions and an example (§ 9), neither an open one nor a failed start.

**Rejected.** A `SecurityFilterChain` for `/zico/**`, as the Epic's Spec said first. Failing at startup without a dedicated
chain: it forces the developer to write one. Leaving `/zico/` open with a warning.

### Behaviour in every case

| | With Spring Security | Without Spring Security |
|---|---|---|
| `basic` | 401 without, 200 with zico's credentials. The application's chains, users and Boot's default protection are unchanged for all other paths and are not asked for `/zico/**` | the same |
| `application`, no dedicated chain | the application starts; as `basic`, and one `WARN` with short instructions and an example chain | **startup fails**, with a message that names `basic` |
| `application`, dedicated chain | the application's rules only, except for `api/…` with a valid API key; zico's name and password have no effect | – |
| JSON API with a valid API key, if one is set | 200 in every row above, without any other login | the same in `basic` |

| Application without Spring Web | |
|---|---|
| no web server (command line, batch) | nothing is created; one `WARN` (§ 9). Both modes the same, no startup failure |
| WebFlux | the same |
| servlets without Spring MVC (for example Jersey) | the same |

"Without Spring Security" means that there is no bean `springSecurityFilterChain`, whatever is on the class path.

### What counts as a dedicated chain

**Choice.** For each console request the front filter asks the chains of `FilterChainProxy.getFilterChains()` twice: which is
the first that matches the request, and which is the first that matches the same request with `zico` replaced by a name that
nobody uses. If the chain is found and is **another** one, it takes the request because of its name: it is dedicated.

| The application has | Result |
|---|---|
| only chains made by Boot, or no `SecurityFilterChain` bean at all | HTTP Basic of zico |
| one chain for everything, also with `permitAll`, with `securityMatcher("/**")`, **or with a rule for `/zico/**` inside it** | HTTP Basic of zico; that rule is not asked |
| chains for other paths only (`/api/**`), or by file type (`*.css`, `/**/api/**`) | HTTP Basic of zico |
| a chain with `securityMatcher("/zico/**")`, alone or before a catch-all, also with other paths beside it | the application's chain only, except for a valid API key |
| a chain for a part of the console, for example `securityMatcher("/zico/", "/zico/ui/**")` | that chain for its part; HTTP Basic of zico for the rest, here the JSON API and the static files |
| `web.ignoring()` for `/zico/**` | open: the developer said so explicitly |

- Run (E7 and its extension in E4), equal on both lines, also with a context path and a servlet path. A chain that takes every
  `*.css` and every `/api/` does not open these paths of the console, neither alone nor beside a dedicated chain. Not run: a
  chain that lists `/zico/**` among other paths, and one that covers only a part of the console; tests in `ZICO`.
- Paths written as `/zico/;x=1`, `//zico/` or `/%7Aico/` never open the console (run: 401 or 400).
- **Every doubt means "not dedicated"**: an exception in the check, or no chain found. Then HTTP Basic protects the console. An
  ignored path is a chain without filters in `getFilterChains()` (read: `WebSecurity.performBuild`), so it counts as dedicated
  without a special case.
- The rear filter answers only requests that the front filter has marked with an attribute. A forward from inside the
  application cannot reach the console without passing the check.
- With `@EnableWebSecurity(debug = true)` the bean is a `DebugFilter`; `getFilterChainProxy()` gives the real one (read:
  `DebugFilter` 6.5.11 and 7.2.1; not run, test in `ZICO`).
- On Security 6.5 the first question writes one line "Cache miss" at `WARN`. It is gone when the question runs inside the filter
  of `HandlerMappingIntrospector.createCacheFilter()` (run). The class is gone in Framework 7.1.1, so it is looked up by the
  bean's name.

The same question is asked once at `ApplicationReadyEvent`, with a request made for this purpose, so that the warning (§ 9) and
a generated password are normally in the log before anyone opens the console (run, E4: the right answer in every variant). It
asks for the start page only. When the dedicated chain does not take a later request, the password and a warning of its own,
which names the path, follow with that request (§ 9).

**Rejected.** `FilterChainProxy.getFilters(String)`: fails on 3.5 (run, E7). Asking once and remembering: matchers may look at
more than the path. Counting a rule for `/zico/**` inside a catch-all chain: it is not visible from outside; a wrong guess would
open the console.

### What the developer writes

A chain for `/zico/**`, ordered before the chain for all other paths. The text is in § 9: the warning prints it, and the guide
page shows the same bean. It uses HTTP Basic; an application whose users have no password puts its own login there, for example
OAuth2 or SAML. Without that nobody can open the console: the chain is dedicated, so zico's password has no effect either (run
with a JWT resource server, E10: 401 for both). An application that takes only tokens stays in mode `basic`, as a browser sends
no token by itself.

**The pattern is `/zico/**` in every application**, also with a context path or with `spring.mvc.servlet.path`.
`securityMatcher(String)` adds the servlet path itself (read: `HttpSecurity.createMvcMatcher` in 6.5.11, the builder with
`basePath` in `ServletWebSecurityAutoConfiguration` of Boot 4.2.1; run, E10). With `spring.mvc.servlet.path=/app`, a pattern
`/app/zico/**` never matches: the chain is not dedicated, and HTTP Basic stays. Where Boot protected the other paths, that
protection is gone all the same, and every other path of the application is open (run, E10).

**An application without a chain of its own needs a second chain, for all other paths.** Boot takes its chains away as soon as
the application has a `SecurityFilterChain` bean. With the chain for `/zico/**` alone, **every other path is open without a
login** (run, E10: `/hello` changes from 401 to 200). What the second chain has to contain depends on what was there:

| Chain in use before | What the warning says about a second chain |
|---|---|
| only `defaultSecurityFilterChain`, made by Boot | prints a bean that does exactly the same: every request needs a login, by form or HTTP Basic (read: `SpringBootWebSecurityConfiguration` 3.5.16, `ServletWebSecurityAutoConfiguration` 4.2.1; run, E10) |
| no `SecurityFilterChain` bean at all: Boot's security is excluded, and the application has its own `@EnableWebSecurity` | prints the same bean, with "Spring Security" instead of "Spring Boot" in the text. Spring Security then protects every path by itself, with the same content (read: `WebSecurityConfiguration.springSecurityFilterChain` 6.5.11 and 7.2.1). Here too the first bean alone changes `/hello` from 401 to 200 (run, E10) |
| other chains made by Boot | **prints no bean.** It names the chains, says what they did and that the new one must keep it, and gives the address of the guide page, which has an example for each: open health endpoints with Actuator (`ManagementWebSecurityAutoConfiguration`), the login or the tokens with OAuth2, SAML or a resource server (`OAuth2ClientWebSecurityAutoConfiguration`, `OAuth2ResourceServerJwtConfiguration` and `Saml2LoginConfiguration` in 3.5.16). Read; Actuator and a JWT resource server were also run (E10), **OAuth2 login and SAML were not** |
| at least one chain of the application | nothing: Boot's chains are gone already |

"Made by Boot" is read from the bean definitions: the class that declares the chain is below `org.springframework.boot` (run,
E10, equal on both lines).

**Reason.** The printed bean is safe only where it equals what was there. Run (E10) on both lines, in the other applications it
would close too much: with Actuator `/actuator/health` without a login changes from 200 to 401, which can make an orchestrator
restart the application; with a resource server `/hello` with a valid token changes from 200 to 401.

**Rejected.** Printing the bean always, with a remark that it is a starting point: whoever copies it from the log misses the
remark. Printing a fitting bean for each case: `EndpointRequest` is in different packages in 3.5 and 4.x, and OAuth2 and SAML
need settings that only the application knows. These examples are on the guide page (§ 9), which has room to say what to adapt.

With a login page, htmx can receive the page instead of a fragment after the session has expired. `js/zico.js` therefore reloads
the whole page, but **only when the request met a login page**:

| What the request got (first match wins) | Login page? |
|---|---|
| an answer with `HX-Redirect` or `HX-Refresh`: `zico-app` answers an expired session with 401 and `HX-Redirect` | no; htmx follows the header, and the script does nothing |
| an answer that was redirected, or a 2xx without the header `X-Zico` | yes |
| no answer at all: htmx does not follow a redirect to another origin (`mode: 'same-origin'`), as OAuth2 and SAML logins send it | the script asks the same URL once more, with `HEAD`, the same headers and `redirect: 'manual'`; **if the answer is a redirect, yes**, else no |
| 5xx, or 4xx without `X-Zico` | no |
| an answer that broke off in its body | no, without the second question: it had an answer |
| every other answer: 2xx and 4xx of the console | no; htmx swaps it in, such as the 400 for a wrong filter with its message |

Where it is no login page, an error is shown in the place of the content, and the page never reloads. Nothing is swapped and
no URL is pushed then:

| Target of the request | Place of the error |
|---|---|
| `#detail` | its content |
| the row "Loading more…" | that row; it does not load again |
| `#console` (a filter, the search, back and forward) | the rows of the list; header and filters stay usable |

The texts are `The server answered <status>.`, `No answer from the server.` (also when the second question has none within
10 seconds) and, for a login page that does not reload, `Your session has ended.` with "Reload the page".

- The header is on every response of the `Console`, in `zico-app` too, and on the answers that the adapter of Embedded zico
  makes itself: 401, 500, the guide page and the redirect of `/zico`.
- **There is one mark for the page, not one for each request**: the time of the last reload, in `sessionStorage`, which
  survives the reload (`zico.reload`). A login page met less than 10 seconds after that reload shows an error with "Reload the
  page"; a later one reloads and sets the mark anew. Nothing but its age ends the mark. If the storage cannot be used, the
  script never reloads by itself.
- Requests for `#detail` may overtake each other, as each row and tab sends its own. The script keeps the last one
  (`htmx:before:request`; closing the pane forgets it), and only its error is shown there: the error of an older one would
  replace the Span that is shown by now. So the rule listens to three events of htmx: this one, `htmx:before:response` and
  `htmx:error`.
- Once a reload has started, further answers to the old page do nothing.
- `js/zico.js` stands before htmx in the page: the detail pane loads as soon as htmx runs, and its answer needs the listeners.
- So parts that are always redirected cause one reload, and then each shows its error, in any order and with new URLs (run, E12:
  detail and next rows, both to `/login` and to another origin). A session that expires later leads to the login page each time
  (run, E12). Only a page that needs more than 10 seconds to meet the login page again would go on reloading.

**Reason.** The detail pane loads itself (`hx-trigger="load"` in `console.jte`) whenever a Span is selected in the URL. A rule
that reloads on any answer without the header would reload for ever for one Span whose detail fails; in `zico-app` Spring's own
error answers have no such header. A mark for each request does not hold: the next rows have a new URL after each reload (`at=…`
with a relative time range), and two parts could reset each other's marks. The second question keeps the page when the
application is stopped: a reload would replace the Call Tree on the screen with the browser's error page (run
with a cut connection, E12: no reload). E12 ran the rule with htmx 4.0.2 on a small page; tests in the console are in § 10.

### Credentials

- `zico.access.username` (default `zico`) and `zico.access.password`, plain text (choice 9). A value that begins with `{bcrypt}`
  or another `{…}` prefix is taken as it is, with one `WARN`, because without Spring Security nothing can check a hash. A user
  name with `:` fails the start: HTTP Basic cannot carry it.
- Comparison: SHA-256 of name and of password, both always compared with `MessageDigest.isEqual`.
- The answer is 401 with `WWW-Authenticate: Basic realm="zico"`, set with `setStatus`. `sendError` would start an error dispatch
  through the application.
- **Generated password**: when none is set (§ 9, Empty values). 18 random bytes, Base64 for URLs, as `LocalUsers.randomPassword`
  of zico. **Made and logged when HTTP Basic first needs it**: with the first request that HTTP Basic has to answer, and at the
  latest at `ApplicationReadyEvent`, unless the chain is dedicated then. This one rule covers a request before that event, a
  chain that covers only a part of the console, and a check that fails later. In mode `application` with a dedicated chain for
  everything none is made.
- The password is made once per JVM, under a lock, and kept in a static field, so a DevTools restart keeps it (the jar is not in
  the restarted loader; Agent design, § 5). It is logged once at `WARN` (§ 9).
- **As long as there is no password, every request that reaches HTTP Basic gets 401**, also when making one fails. Nothing is
  ever compared with an empty or missing password.

### API key

For automated tools (choices 7 and 8). HTTP Basic is enough for them in `basic`, but with a login page of the application in
mode `application` a tool has no way in.

**Choice.**

| | |
|---|---|
| Property | `zico.access.api-key`, plain text, at least 16 characters; a shorter one stops the start with a message (empty: § 9, Empty values) |
| Default | not set, and then there is no API key. **None is generated** |
| Header | `X-API-Key: <key>`. Not accepted as a query parameter, because URLs end up in logs |
| Where | only `GET` and `HEAD` for the paths `api/…` below `/zico/`. Pages, fragments and static files ignore it |
| Rights | the same reading access as the user of HTTP Basic; Embedded zico has no request that changes anything |
| Modes | both, wherever the console is protected: `basic`, and `application` with and without a dedicated chain |
| Missing or wrong key | as if the header were not there: HTTP Basic or the application's chain decides |

```
curl -H "X-API-Key: $KEY" "http://localhost:8080/zico/api/spans?err=1"
```

- The front filter checks the key before it asks for HTTP Basic and before it looks for a dedicated chain. With a valid key it
  answers itself. So the key opens the JSON API **past the application's own rules**. That is its purpose, and the reason why it
  exists only when the developer sets it.
- The check and the answer use the same decoded path, so no spelling of a URL can pass the check as `api/…` and be answered as
  something else.
- Compared like the password: SHA-256, then `MessageDigest.isEqual`. The key is never logged.
- It is independent of `zico.access.password`: a tool gets a key that can be changed without changing the developer's login, and
  it cannot open the pages.

**Reason.** A key that is only in the header needs no session, no login page and no Spring Security, and works the same on all
supported versions.

**Rejected.** Generating one like the password: in mode `application` every start would open a way past the application's rules
that nobody asked for. `Authorization: Bearer`: applications use it for their own tokens. Keys with users, rights or expiry: one
developer and one application do not need them.

`zico-app` is not changed: when its security is on, its JSON API takes HTTP Basic with its local users, also with single
sign-on.

### CSRF and headers

**Choice.** No CSRF tokens: Embedded zico answers only `GET` and `HEAD`, and neither changes anything. Headers in both modes,
set by the console:

| Header | Pages, fragments, JSON | Static files |
|---|---|---|
| `Cache-Control` | `no-store` | `no-cache`, with an `ETag` from the content |
| `X-Content-Type-Options` | `nosniff` | `nosniff` |
| `X-Frame-Options` | `DENY` | – |
| `Content-Security-Policy` | `default-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'` | – |

The guide page (§ 9) is made by the adapter of Embedded zico, not by `Console.handle`. The adapter sets the headers of the
column "Pages" and `Content-Type: text/html;charset=UTF-8` on it, so it is protected like every other page.

`X-Zico: 1` is on all of them, on 304, 400, 404 and 405 too. `Console.PAGE_HEADERS` is the first column with it. A request
with the `ETag` of a static file in `If-None-Match` gets 304 without a body.

`zico-app` keeps the headers it has today; its adapter leaves these four out and adds only `X-Zico`.

A policy of the application applies in addition, so the pages must work without inline script and style:

- bar widths and indents become `data-w` and `data-pad`, which `js/zico.js` applies as properties; column widths become CSS
  classes;
- the inline script of `csrfMeta` becomes `js/csrf.js`, in `zico-app` only, after the two meta elements and before htmx;
- `<meta name="htmx-config" content='{"includeIndicatorCSS":false}'>`, or htmx adds a style of its own.

**Reason.** Run (E8, Chrome): with `default-src 'self'` the console works without a single violation. The stricter parts of the
table were not in that run; run since with the console itself (`LINKS`): no violation either, and the browser test of `ZICO`
keeps covering them. One report is expected: htmx sends back and forward without `mode: 'same-origin'`, so when such a request
is redirected to a login page at another origin, the browser reports `connect-src`; the page reloads as it should.

**Rejected.** A nonce for each page: it does not help against the policy of the application.

## 7. From the Agent to the Store

The Agent's side is settled in the Agent design: the transport and its queue in § 2 and § 3, the order of calls, late
registration, and shutdown. This section says what the receiver does.

### Receiver

**Choice.** `TraceReceiver` implements the service `traces`. It indexes on the calling thread and starts none.

| `IngestResult` | Answer | Why |
|---|---|---|
| `ACCEPTED` | `true` | stored |
| `UNKNOWN_SESSION` | `false` | the Agent starts a new session and sends the record once more |
| `REJECTED` | `true`, one `WARN` a minute at most | the block is unreadable; sending it again never helps. The same decision as "Malformed agent payloads are accepted with 202" in ADR 001 |
| an exception | goes to the Agent | it logs and counts it; the receiver hides nothing |

- The trace id is written as 16 digits when the low half is 0, else as 32, as the header of the HTTP output
  (`DTraceContext.getTraceIdHex`). Otherwise the same trace would have two ids in the embedded and an external zico.
- A rejected block of symbols ends the session in the collector. The next trace then gets `false`, and the Agent sends all
  symbols again.
- After `close` the receiver throws before it stores anything.

### All or nothing

The Agent design leaves open whether an exception of `traces` means that nothing was stored (§ 2, Seams, "An exception of
`traces`").

**Choice.** `MemoryStore` gets an `addAll` of its own: one lock for all Spans of a trace, sizes computed before the first is
added. **An `Exception` means that nothing was stored. An `Error` promises nothing.** `BridgeTraceTransport` tells the two
apart:

| | second attempt | when the record is given up |
|---|---|---|
| `Exception` | yes, as the Agent design says | its Spans are marked as unsent, so the chunk around them stores them |
| `Error` | **no**: the record is given up at once, logged and counted | its Spans keep their mark, so nothing stores them again. The next record starts a new session |

**Reason.** With the sizes known, adding can only fail for lack of memory. That can happen between two Spans, and undoing it
needs memory as well. A second attempt after an `Error` would store the Spans again that the first one had stored. Losing one
trace after an `OutOfMemoryError` is harmless; a Span stored twice is confusing, and sending again needs memory that is short.

The size and the number of Spans are then published once for each trace. A search that runs at the same moment may still find
only some Spans of a trace, as the contract of `TraceStore` allows.

**Rejected.** Promising it for every `Throwable`: it cannot be kept.

### Needs from the bridge

All in JDK types. What is there already is only named.

| Call | Direction | Types | Thread | Blocking | Lifetime |
|---|---|---|---|---|---|
| `provide("traces", receiver)` | zico to Bridge | `Runnable provide(String, Object)`; receiver is `Function<Object[], Boolean>` | the one that creates the context | no | from the creation of `EmbeddedZico` until its removal |
| one block | Agent to zico | row of six values: `Integer`, `String`, `Long`, `Long`, `Boolean`, `byte[]` (Agent design, § 3); answer `Boolean` | the output's own thread, one call at a time, in order | until the block is indexed and stored; no I/O | the array belongs to the receiver; nothing else is kept |
| removal | zico to Bridge | the `Runnable` from `provide` | the one that closes the context | no; a running call may still arrive | – |

Changes to what the Agent design says:

| Where | Change |
|---|---|
| § 2 "An exception of `traces`", and the row "whether an exception …" of § 3 | "nothing was stored" for an `Exception`, "may be stored" for an `Error` |
| § 2 Seams, the row "failed", and § 3 "Bulk": the record is sent once more after an exception | only after an `Exception`. After an `Error` it is given up without a second attempt, and the next record starts a new session, as after "gone" |

Needs from the Starter (`PACKAGING`), in the application's loader:

| Need | Use |
|---|---|
| a helper that registers a service and hides whether there is a Bridge | no second look-up of `Bridge` |
| state and detail that `ZorkaLauncher.start` returned, readable by beans; also "never called, because `zorka` is not on" | the notice of § 9 |
| `zico.enabled`, `server.servlet.context-path` and `spring.mvc.servlet.path` read at the start | expected output `traces`, `ownPaths` |

### Without TCP and HTTP

The user asked in Round 4 to consider bypassing the TCP and HTTP stack, as the Agent and zico are in one address space. **The
accepted path does so already**: the Agent calls `TraceReceiver` through the Bridge, which calls `AgentSessions.submitAgd` or
`submitTrc`. An `HttpHandler` that turns HTTP-shaped messages into calls was only a proposal of the Spec, and the Agent design
rejected it (§ 2, Seams). What is left is the row of six values, and the CBOR body:

| Step | Where | Share |
|---|---|---|
| encode | Agent, output's thread | not measured |
| decode and index | `AgentSessions.submitTrc`, the same thread | the rest of `submitTrc` |
| for each Span: copy its bytes, **compress them with gzip**, collect their Symbols | `SpanIndexer`, the same thread | gzip alone is 27 % of `submitTrc` for a request without further Method Calls, 38 % with 60, **78 % with 4000** (run, E11) |

No request waits for any of this. The tables compare what could still be saved.

| | Over HTTP, to an external zico | `HttpHandler` in memory (rejected) | **Accepted: row over the Bridge** | `AgentSessions` called by the Agent itself | Trace objects instead of CBOR |
|---|---|---|---|---|---|
| Socket, TCP | yes | no | no | no | no |
| Headers, `Content-Length`, status codes | yes | built and parsed again, without a socket | no; the answer is `true`, `false` or an exception | no; the answer is an `IngestResult` | no |
| CBOR body encoded, decoded, compressed for the Store | yes | yes | yes | yes | no |
| Queue and thread of the output | yes | yes | yes | yes | yes, or else the request's thread does the work of zico |
| Second attempt | up to 10, with waits | the same | one, without a wait | the same | one, or none |
| Types that both sides must know | none | none | none, only JDK types | `AgentSessions`, `IngestResult` | the trace classes of `zorka-core`, or a row for each Method Call |

What each of the two further steps means, against the accepted path:

| | `AgentSessions` called by the Agent itself | Trace objects instead of CBOR |
|---|---|---|
| **Removes** | the row, its boxed numbers, the mapping of `IngestResult` to a `Boolean`. No header, status or thread: they are gone already | encoding, decoding, and for each Span the copy, gzip and Symbols; also the Symbols in the session; with them "session unknown" and the reset |
| **Gains** | nothing that a user could notice: some objects for each block, next to a body that is indexed. The Agent would also learn that a block was rejected, and why; the receiver logs that already | CPU time on the output's thread, not on the request's: for `submitTrc` at least the share of gzip above, most of it for large traces. For the Agent's side it is **not measured** |
| **Changes in the Agent design** | § 2 Seams (table of answers), "Classes with the same name"; § 3 "Meeting point", "Services", "Bulk", "Version check". Classes: `Bridge`, `TraceTransport`, `BridgeTraceTransport` | the same sections, and § 2 "One copy of everything", § 3 "Two trace outputs at once". Classes: also `ZicoOutput`, `LTraceOutput`, `TraceMarker`, `TracerModule`; in zico a second way beside `SpanIndexer` |
| **Keeps** | queue, second attempt, checks of `AgentSessions` and the Store | the queue and the Store's limit. The checks of the body have nothing to check, and the recognition of a trace that was sent twice has to be made anew |
| **Risks** | the Agent is in the bootstrap loader and cannot see classes of the application's loader. It would need reflection on zico's classes, or those classes on the bootstrap path, where they win over the application's. Each version of zico would have to fit the Agent | **memory**: a Span as objects takes 1.4 times the size of one with compressed bytes for a request alone, 2.8 times with 60 Method Calls and 12.4 times with 4000 (34 and 417 kB; run, E11). The same limit holds that many fewer Spans. Two ways from Agent to Store could show the same trace differently. The Store must not keep objects of the Agent, only what is made from them |

- **The Store does not need the bytes.** They are the choice of `SpanIndexer`. `MemoryStore` only asks a payload for its size,
  and `CallTrees.of` accepts a `DecodedPayload`, which holds the Call Tree as objects. Run (E11): the unchanged `MemoryStore`
  gives the same Call Trees with it.
- **Neither touches zico itself**: `/agent/**` of `zico-app` stays as it is, and its answers carry `Content-Length` as before.
  Embedded zico has no such URL.
- **Choice** (21 of the user): the accepted path stays, and the Agent design does not change. The first step saves nothing worth
  a dependency between two class loaders. The second saves CPU time that no request waits for, and pays with memory, which is
  what limits Embedded zico: it keeps its traces in the application's heap, and a large trace would take about 12 times more of
  it. The perf scenarios of `PERF-ZTX` have a side with Embedded zico, so `PERF` shows what it costs as a whole; a profile there
  would show the share of the encoding and of gzip.
- If gzip turns out to matter, `SpanIndexer` can compress less, or only large Spans. That is a change inside zico, and the Agent
  design stays as it is.

### Both outputs at once

Settled in the Agent design (§ 3, "Two trace outputs at once"). For the user: with `zorka.tracer.net.http.url` set too, both
zicos show the same trace with the same ids and the same number of Spans. When the external one is down, the embedded one goes
on; traces that the external one misses are not sent later. The test of `ZICO` for this compares both, before, during and after
an outage.

## 8. Store

### Limit

**Choice.** `zico.store.memory.max-size`. Not set: the smaller of 512 MiB and a quarter of `Runtime.maxMemory()`. A set value is
used as it is, with one `WARN` above half of `maxMemory()`. The size counted is the estimate that zico uses today, **without a
correction factor**.

**Reason.** Run (E9), a Store of 64 MiB filled with realistic traces:

| JVM | Heap used, compared with the reported size |
|---|---|
| JDK 17, G1 | 0.91 to 1.02 |
| the same without compressed oops | 1.03 to 1.16 |
| JDK 25, compact object headers | 0.84 to 1.01 |
| JDK 25, ZGC | 1.06 to 1.75; includes partly filled pages of the collector |

At most 16 % too low without ZGC, with a limit of a quarter, needs no factor. Above 32 GB of heap, where compressed oops are
off, the default is 512 MiB anyway.

The reported size leaves out:

| What | Size (run) |
|---|---|
| Symbols of the Agent Session | 7 to 9 MB for 20,000 methods; grows with the code of the application, not with time |
| 256 waiting traces of 100 Method Calls | 2 MB |
| 256 waiting traces of 4096 Method Calls, the most that one can have by default | 68 to 96 MB, without attributes; only when nothing takes them |

**"Keeps its limit under load"** means both: the reported size is never above the limit, and there is no `OutOfMemoryError` at
`-Xmx512m` with the default of 128 MiB. Run for the Store alone, with searches in parallel: G1 and ZGC at 512 MB, and Serial GC
at 256 MB. About 43,700 Spans fit into 128 MiB, and a search through all of them takes 44 ms. `ZICO` repeats it in an
application, which also uses memory itself.

**Rejected.** `SoftReference`s: they fill the heap of the application first. A limit by number of Spans: a Span takes 2 kB or 34
kB.

### Life cycle

**Choice.** One Store for each context with a web server and `zico.enabled=true`. It is created with the context and gone with
it.

| Event | What happens |
|---|---|
| start | the receiver registers when `EmbeddedZico` is created, before the web server accepts requests; the Agent then hands over the waiting traces, among them the start-up trace |
| context closes or fails to start | the service is removed first, then the Store is closed. `destroy()` of the bean covers both, as Spring destroys the beans created so far when a start fails (read: `AbstractApplicationContext.refresh` calls `destroyBeans()`, 6.2.19 and 7.1.1) |
| DevTools restart | the new context begins with an empty Store. Traces that end in between wait at the Agent (at most 256) |
| several contexts with Embedded zico, also cached test contexts | the oldest registered one receives. The others show the notice "another console receives" (§ 9) and take over when it closes |
| child contexts, among them that of the management port | the filters are only in the context that has the property and a web server of its own |

- Statics of the module: the generated password, "already said" marks for messages, and an ordered list with one number for each
  open console. A console takes the next number when it registers its receiver, under the same lock, and removes it when it
  closes. **The lowest number receives**, as at the Bridge the oldest registered one; every other console shows the notice and
  asks the list again for each page. None of the statics refers to a context or to a class of the application, so the restarted
  loader can be collected (test in `ZICO`).
- Traces are lost with the process. That is the purpose of a Memory Store; whoever needs more uses an external zico.

**Rejected.** Keeping the Store over a DevTools restart: it would have to live in a static field, and Call Trees of old classes
beside new ones mislead. One Store for all contexts of a JVM: it would belong to none, and access could follow two
configurations.

## 9. Switches, keys and messages

### Keys

| Key | Default | Meaning |
|---|---|---|
| `zico.enabled` | `false` | turns Embedded zico on. It does not turn Zorka on; that is `zorka=true` |
| `zico.access.mode` | `basic` | `basic` or `application` (§ 6) |
| `zico.access.username` | `zico` | user of HTTP Basic |
| `zico.access.password` | generated | password of HTTP Basic, plain text |
| `zico.access.api-key` | none | key for the JSON API in the header `X-API-Key`, at least 16 characters (§ 6) |
| `zico.store.memory.max-size` | 512 MiB, at most a quarter of the heap | limit of the Store; zico has the same key with the default 256 MB |
| `zico.ui.page-size`, `zico.ui.filter-defs`, `zico.ui.trace-types` | as in zico | see `backend/README.md` |

With `zico.enabled=true` and an Agent that runs, the tracer has the expected output `traces` and is on, unless
`zorka.tracer=false`. `tracer.min.trace.time` is 0 in the Embedded Agent, so ordinary requests show up (Agent design, § 4 and §
5).

Without `zico.enabled=true` nothing is created and `/zico/` answers like any unknown path.

**Keys of the full zico** that mean nothing here (`zico.store.type` other than `memory`, `zico.store.files.*`,
`zico.store.elastic.*`, `zico.security.*`, `zico.collector.*`, `zico.dump.*`): one `WARN` that lists them, never a failure.
**Reason**: a configuration shared with a real zico must not stop an application. A wrong *value* of a key of the table stops
the start with Boot's own message, as for any key.

**Names.** `zico.access.*` is new and not `zico.security.*`, because that means users with roles and single sign-on in the full
zico. **Rejected**: the same names with another meaning.

**Binding.** `zico.access.*` and `zico.store.memory.max-size` are bound to one typed class `ZicoProperties` with
`@ConfigurationProperties`, the size as `DataSize`; `zico.enabled` is read by the condition of the auto-configuration and by the
Starter, and is in the same class for the IDE. Boot's annotation processor writes their metadata. Only `zico.ui.*` is bound
differently (§ 2, Settings of the console).

**Empty values.** An empty `zico.access.password` or `zico.access.api-key` counts as not set. So
`zico.access.api-key=${ZICO_API_KEY:}` means "no API key" where the variable is missing.

### Cases

**The console opens without an Agent too**, and says why it is empty. **Reason**: a missing Agent is the most common first
mistake, and the page is where the developer looks. **Rejected**: 404, which looks like a wrong URL or a missing dependency.

| Case | `/zico/` | Log, once per JVM |
|---|---|---|
| all well | the console | `INFO`: started |
| Agent not running: `zorka` not on, not in the JVM, start failed (choice 10) | opens with the same protection; the notice says why it is empty and what to do | `WARN`: no agent |
| `zorka.tracer=false` | the same, naming the key | `WARN`: tracer off |
| a Standalone Agent is attached | the same: it sends to its own zico | `WARN`: no agent, with that reason |
| versions of Starter and Runtime differ | the same | the message of the Agent design; no second one |
| another context receives | a notice; the console stays empty | `WARN`: another console |
| no web server, WebFlux, no Spring MVC | does not exist | `WARN`: no servlet application |
| `application` without Spring Security | the application does not start | `FailureAnalyzer` |
| `application` without a dedicated chain | the application starts; HTTP Basic | `WARN`: no chain, with instructions and example |
| `application`, and the dedicated chain does not take every path of the console, or the check fails for a request | the application's rules for what the chain takes; HTTP Basic for the rest | `WARN`: path not covered |
| `zico.access.api-key` set, but shorter than 16 characters | the application does not start | `FailureAnalyzer` |
| `zico.access.username` contains `:` | the application does not start | `FailureAnalyzer` |

### Messages

Through slf4j, logger `com.jitlogic.zico`, so the application's logging settings apply.

| Case | Text |
|---|---|
| started | `Embedded zico shows this application's traces at http://localhost:8080/zico/ (at most 128 MB in memory).` |
| password | `Embedded zico: user 'zico', generated password <password>, at http://localhost:8080/zico/. Set zico.access.password to choose your own.` |
| hash as password | `zico.access.password looks like a hash. It is compared as plain text; hashes are not supported here.` |
| limit | `zico.store.memory.max-size is 400 MB, more than half of the heap (512 MB). The application may run out of memory.` |
| no agent | `Embedded zico is on, but receives no traces: <reason>. <what to do>` |
| tracer off | `Embedded zico is on, but receives no traces: zorka.tracer is false.` |
| another console | `Another application context in this JVM already receives the traces. This console stays empty until that one closes.` |
| no servlet application | `zico.enabled is true, but Embedded zico needs a servlet application with Spring MVC. It stays off.` |
| other keys | `Embedded zico ignores these settings of the full zico: zico.store.type, zico.security.users.` |
| no chain | see below |
| path not covered | `zico.access.mode is 'application', but the SecurityFilterChain for the console does not take /zico/api/spans. Such paths ask for HTTP Basic with zico.access.username and zico.access.password. Use securityMatcher("/zico/**") to cover the whole console, and order this chain before the others.` and the line `Guide: http://localhost:8080/zico/guide#not-covered`. When the check failed: `… but it could not be found out which SecurityFilterChain takes /zico/api/spans: <exception>. …`, with the same line |
| short API key | description: `zico.access.api-key has fewer than 16 characters.` Action: `Use a longer random value, or remove the setting to switch the API key off.` |
| user name with a colon | description: `zico.access.username contains ':', which HTTP Basic cannot carry.` Action: `Choose a name without a colon.` |
| no Spring Security | description: `zico.access.mode is 'application', but this application does not use Spring Security, so nothing would protect /zico/.` Action: `Add Spring Security with a SecurityFilterChain for /zico/**, or set zico.access.mode to basic.` |

The warning for mode `application` without a dedicated chain, in full. The pattern is always `/zico/**` (§ 6):

```
WARN zico.access.mode is 'application', but this application has no SecurityFilterChain of its own for /zico/**.
Until there is one, /zico/ asks for HTTP Basic with zico.access.username and zico.access.password.
To let the application's security decide, add this bean to a @Configuration class and put in a role of yours:

    @Bean
    @Order(1)
    SecurityFilterChain zico(HttpSecurity http) throws Exception {
        return http.securityMatcher("/zico/**")
                .authorizeHttpRequests(a -> a.anyRequest().hasRole("DEV"))
                .httpBasic(withDefaults())
                .build();
    }

@Order(1) puts it before a chain for all other paths. A rule for /zico/** inside another chain is not enough.
If your users have no password for HTTP Basic (OAuth2, SAML), replace httpBasic by the login of your application.
If it takes only tokens, set zico.access.mode to basic.
The pattern stays /zico/** with a context path and with spring.mvc.servlet.path.
<second chain>
To keep HTTP Basic without this warning, set zico.access.mode to basic.

Guide: http://localhost:8080/zico/guide#<part>
```

`<second chain>` depends on the chain in use (§ 6). Only Boot's `defaultSecurityFilterChain`, or no `SecurityFilterChain` bean
at all, then with "Spring Security" instead of "Spring Boot":

```
IMPORTANT: add this bean too. So far Spring Boot protects all other paths, and it stops doing so as soon as
the application has a SecurityFilterChain. This one does the same as Spring Boot:

    @Bean
    SecurityFilterChain others(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .formLogin(withDefaults())
                .httpBasic(withDefaults())
                .build();
    }
```

Other chains made by Boot:

```
IMPORTANT: add a chain for all other paths too. So far Spring Boot protects them (managementSecurityFilterChain),
and it stops doing so as soon as the application has a SecurityFilterChain. Your chain must keep what Spring Boot
did: with Actuator, permit the health endpoint without a login; with OAuth2, SAML or a resource server, keep that
login or those tokens.
The guide below has a complete example for each of these.
```

With a chain of the application there is no such paragraph.

`<part>` is `other-paths` when the warning speaks of a second chain, else `chain`.

- `<reason>` and `<what to do>` follow the state that the Starter hands on: `zorka is not switched on` / `Set zorka=true`;
  `the agent is not in this JVM` / the text of the Agent design; a failed start / its detail. The notice on the page has the
  same words.
- The URL uses `https` when `server.ssl` is configured. Without a known port, as with a war in an external container, only the
  path is given (§ 5).
- The password is in the log on purpose, as Boot does with its own generated user. Whoever collects logs centrally sets one.

### Guide page

**Choice** (22 of the user). `<context path><servlet path>/zico/guide` is a page of Embedded zico, served from its jar. **A
message that needs the guide ends with one line `Guide: <address>`**, a full address that leads to the right place on the page,
written by the same rule as every other URL here. Nothing follows the address in its line, so that a console or an IDE makes it
a link.

| Place on the page | What it says | Message that leads there |
|---|---|---|
| `#chain` | the chain for `/zico/**`: where the bean goes, the role, the login, the pattern with context path and servlet path | no chain, when the application has chains of its own |
| `#other-paths` | why a second chain is needed, and a complete example for each case: Boot's default (also where there is no bean at all), Actuator, OAuth2 login, SAML, resource server; the imports for Boot 3.5 and for 4.x, where they differ. For any other chain that Boot made, such as those of an authorization server: how to find Boot's class by the name of the bean, and that its content is to be copied | no chain, when the application has none of its own |
| `#not-covered` | how to find which paths the chain does not take: its pattern, or another chain that is ordered before it and takes them. When the check failed: that the exception in the message comes from a matcher of one of the application's chains, and that HTTP Basic protects the path meanwhile | path not covered, in both forms |

- The page has the same protection as every path of the console (§ 6). When there is no dedicated chain, that is HTTP Basic, and
  a generated password is logged just before the warning. When there is one, but it does not cover every path, the application's
  login opens the page if the chain takes `/zico/guide`, else HTTP Basic does.
- Its text is one HTML file in `zorka-spring-zico`, put into the console's frame with `Console.layout`. It has no script of its
  own and no external URL. `zico-app` has no such page.
- `docs/SPRING_BOOT_GUIDE.md` (`GUIDES`) stays the guide for everything else. Its section on Embedded zico has no chain of its
  own: it names the setting, the warning and this page, which is there in both modes.
- **Where the examples are**: the bean for `/zico/**` and the second one that equals Boot's default are in the warning and on
  the page, nowhere else, and a test compares the two. The examples for Actuator, OAuth2, SAML and tokens are only on the page.
- **Every other message is complete without the guide**: it names the setting and what to do. This holds above all where the
  application does not start or has no web server, so that no page could be opened: API key too short, user name with a colon,
  no Spring Security, no servlet application.

**Reason.** The two messages that need the guide appear only where there is a console, so the page can be opened as long as the
application runs. It needs no internet access, always fits the version in use, and its address does not depend on where the
project is published.

**Rejected.** `docs/SPRING_BOOT_GUIDE.md` at the project's public repository: needs internet access, and an address that fits
the version exists only after a release is tagged. A file in the jar without a URL: the developer would have to find and unpack
the jar. A page that is open without a login: the console would no longer be closed as a whole.

## 10. Work that follows

### Sizes

| Part | Zipped |
|---|---|
| console classes (`ui`, `web`, `api` of today) | 102 kB |
| compiled templates | 59 kB |
| CSS, JS, htmx with licence | 25 kB |
| collector | 60 kB |
| 20 classes of zorka-common | 37 kB |
| jte runtime | 55 kB |
| adapter, access, receiver, guide page (estimated) | 50 kB |
| **Sum** | **about 0.39 MB**, limit 1 MB |

Measured on today's classes, except the estimate.

### Changes in the Agent

None beyond part 9 of `AGENT-CORE` (Agent design, § 7), with one detail: `BridgeTraceTransport` treats an `Exception` and an
`Error` of `traces` differently: after an `Error` there is no second attempt and no "unsent" mark (§ 7). Its unit test covers
both.

### Review Checklist

Entries of the workspace's `CLAUDE.md` that change with `ZICO`:

| Entry | Change |
|---|---|
| no external URLs in zico templates or static files | the paths are `backend/zico-console/src/main/` and `backend/zico-app/src/main/` |
| zico configuration only under `zico.*`, typed `@ConfigurationProperties` | the settings of the console are the record `UiSettings`, bound with `Binder`; all other `zico.*` keys of Embedded zico follow the rule |
| Spring-free modules | add `backend/zico-console`, which has no servlet API either |
| only the Spring Adapter may use Micrometer | Embedded zico may register one `ObservationPredicate`, which hides its own requests, and nothing else. ADR 009, "Only the Spring Adapter uses the application's telemetry", needs the same addition |
| zorka-common only through its low-level parts | also holds for `spring/zorka-spring-zico`, which packs only what the collector needs |

### Tests

| In | What |
|---|---|
| `zico-console` | `handle` for every path, method and wrong parameter, with both link roots; JSON writer (deep Call Tree, special characters); no inline style or script; no external URL |
| `zico-collector` | `addAll`: order, eviction inside one trace, failure before the first Span leaves the Store unchanged, status once per trace |
| `zico-app` | its tests, with changed paths and classes only; htmx at `/zico/js/htmx.min.js`, also on the sign-in pages before a login; JSON answers compared with recorded ones; metadata of `zico.ui.*` against the record |
| `zorka-spring-zico`, started Tomcat on Boot 3.5 | both modes with and without Spring Security; API key: right, wrong and missing, in both modes, beside a dedicated chain, on pages, too short, never in the log; the full text of the warning in each of its forms, also in an application without any `SecurityFilterChain` bean, and the one for a path that is not covered, by its pattern and by the order of the chains; the chains exactly as the warning prints them: with context path and with `spring.mvc.servlet.path` the first is dedicated, and with both another path still gives 401 where Boot had made only `defaultSecurityFilterChain` or where there was no bean; the line `Guide:` is the last one of both warnings, and its address answers 200 and has the place it leads to, with context path, with servlet path and with a random port: with HTTP Basic when the chain is missing or does not take `/zico/guide`, with the application's login when it does; the guide page has the headers of a page; no message for a start that fails names the guide; the two beans of the warning are the same on the guide page; every example of the guide page is compiled with its imports for 3.5; started applications show that the examples for Boot's default, Actuator, a JWT resource server and OAuth2 login (up to the redirect to the provider) keep what Boot did; the one for SAML is only compiled; the guide page has no external URL; **with Actuator, and with a JWT resource server, the warning prints no second bean and names Boot's chain, and before any chain is added `/actuator/health` and a valid token still give 200**; password: a request before `ApplicationReadyEvent`, a chain for a part of the console, a check that throws after the start, failure to make one (401 each time without the right password, never open); every row of "What counts as a dedicated chain", with `web.ignoring()` and `debug = true`; Boot's default protection and an own chain unchanged for other paths; context path and servlet path; generated password logged once; every case and message of § 9; receiver with real blocks of the Agent's encoder; no observation of `/zico/**`; three contexts, of which the oldest closes: exactly one console has no notice; the `WARN` in applications without a web server, with WebFlux, and with a servlet container but no Spring MVC; content of the jar: packages, licences |
| zorka-e2e, suite `embedded`, Boot 3.5, 4.0, 4.1, 4.2 | a request's trace in list, Call Tree, Stats and Trace tab, and in the JSON API with an API key, with and without context path; browser run under a strict policy, no request outside `/zico/`; login page and expired session; a 500 on the detail request does not reload the page, in `zico-app` neither; only the detail request always redirected, and detail and next rows both always redirected with a relative time range: one reload each, then the error; the same with a redirect to another origin; a stopped application does not reload the page; a session that expires twice on the same search, more than 10 seconds apart, leads to the login page both times; load at `-Xmx512m`; an external zico beside it, with an outage; DevTools restart, old loader collected; applications without Spring Web and without Spring Security; the address in the `Guide:` line of a real log opened on every Boot line, every example of that page compiled with its imports for 4.x on 4.2, and the one for Actuator started there; added size of the jar |

### Proposed split of `ZICO`

Eight leaves, each below about 1500 changed lines, not counting moved ones:

| # | Part | Delivers | Needs | Size |
|---|---|---|---|---|
| 1 | `JAVA17` | collector on release 17, `MemoryStore.addAll` | – | 200 |
| 2 | `CONSOLE` | module `zico-console`: moved classes and templates, `Console`, JSON writer, `UiSettings`, htmx copied; thin controllers in `zico-app` | 1 | 1400, and about 2000 moved |
| 3 | `LINKS` | link root, no inline style or script, `csrf.js`, reload after a login page | 2 | 500 |
| 4 | `EMBEDDED` | module `zorka-spring-zico`: relocation, filter with mode `basic`, Store and limit, receiver, life cycle, keys and messages | 3 | 1400 |
| 5 | `ACCESS` | mode `application`, its warnings and startup failure, API key, own requests not observed, tests of all combinations | 4 | 1150 |
| 6 | `GUIDE-PAGE` | the page `/zico/guide` with its examples, the line `Guide:` in the warnings, their tests | 5 | 600 |
| 7 | `E2E` | suite `embedded` for zico | 6 | 1000 |
| 8 | `TRACE-ID` | one trace id in Embedded zico and in Micrometer's exporter | 7, `TRACING` | 200 |

- Against the list in the Spec of `ZICO`: "Agent output" is part 9 of `AGENT-CORE` now. "Access modes" is divided: `basic`
  belongs to the module, which must not exist for a day without protection.
- `SPLIT-RULES.md` aims at 7 to 30 Sub-issues for an Epic: met. They form one chain, as each builds on the one before.

### Limits for the guide

For `docs/SPRING_BOOT_GUIDE.md`; the guide page (§ 9) covers only the chains.

- For development and debugging. Whoever may open `/zico/` sees SQL, URLs, exceptions and attributes of all users' requests.
- HTTP Basic and the API key are readable on the way without HTTPS. There is no lock after wrong ones.
- The API key opens the JSON API past the application's own security rules.
- Traces are gone after a restart; nothing is written to disk.
- In mode `basic` the application's own filters do not see `/zico/**`: no access log, no IP filter made as a servlet filter. The
  web server's access log does.
- A rule for `/zico/**` inside a chain for everything is not used (§ 6).
- The first `SecurityFilterChain` of an application ends the protection by Boot's own chains. Whoever adds one for `/zico/**`
  also needs one for all other paths, which keeps what Boot did for Actuator, OAuth2, SAML or tokens (§ 6).
- An application with a page of its own at `/zico/` cannot use Embedded zico.
- A `DispatcherServlet` that is mapped by code needs `spring.mvc.servlet.path` too.

## Choices of the user

All confirmed by the user on 2026-12-25 and 2026-12-26.

| # | Choice | § |
|---|---|---|
| 1 | Mode `basic`: one filter of ours in front of all others, with and without Spring Security | 6 |
| 2 | Mode `application` without a dedicated chain: the application starts, `/zico/` keeps HTTP Basic and is never open meanwhile, and one warning gives short instructions and an example | 6, 9 |
| 3 | Only a separate chain counts as "dedicated". A rule for `/zico/**` inside a chain that covers everything does not | 6 |
| 4 | Without Spring Security, mode `application` fails the start. A dedicated chain can never exist there, so the setting is a mistake | 6 |
| 5 | `web.ignoring()` for `/zico/**` opens the console to everyone | 6 |
| 6 | The JSON API is there for reading, with the same answers as in zico | 3 |
| 7 | API key: `zico.access.api-key`, header `X-API-Key`, JSON API only, never generated; it works past the application's own rules | 6 |
| 8 | The API key is for Embedded zico only and gives reading access only; `zico-app` keeps HTTP Basic for its JSON API | 6 |
| 9 | The names of the keys, the plain-text password, and the fixed path `/zico/` | 4, 6, 9 |
| 10 | The console opens without an Agent and says why it is empty | 9 |
| 11 | jte is packed inside the jar under another package name, so the application gets no new library on its class path | 2 |
| 12 | `zico-app` writes its JSON with the same small writer as Embedded zico, instead of Jackson: no further dependency | 3 |
| 13 | htmx is at `/zico/js/htmx.min.js` in both applications, instead of `/webjars/…` | 2 |
| 14 | A DevTools restart empties the console | 8 |
| 15 | The generated password appears in the log as plain text | 6, 9 |
| 16 | WebFlux is out of scope; only the constraint on the request handling stays | WebFlux: out of scope, 3 |
| 17 | zico makes and logs its generated password at the first request that HTTP Basic has to answer, and at the latest when the application is ready. When a dedicated chain takes the whole console, no password is made. Round 4: "yes" | 6 |
| 18 | When storing a trace ends with an `Error`, such as `OutOfMemoryError`, that trace is given up without a second attempt. This changes the accepted Agent design, which sends a record once more after any exception. Round 4: "yes" | 7 |
| 19 | The warning about the missing chain also speaks of a second chain, for all other paths. It prints one only when that chain does exactly what Spring Boot did before; else it says in words what the chain must keep; when the application has chains of its own, it says nothing about it. The guide describes it, and the message gives the guide's address. Round 4: "yes, describe in the guide but message must cleanly point to the guide, developer does not have to search"; Round 5, that the warning keeps the second chain where it equals Boot's and gives the address: "yes" | 6, 9 |
| 20 | An empty `zico.access.api-key` means that there is no API key, and an empty `zico.access.password` counts as not set, so one is generated. Round 4: "yes" | 9 |
| 21 | Traces go from the Agent to Embedded zico on the accepted path: a method call without TCP and HTTP that hands over the encoded trace. Handing over objects would take up to about 12 times more memory (E11). Round 5: "yes" | 7 |
| 22 | The guide for the chains is a page of Embedded zico at `/zico/guide`, and the warning ends with its full address. Rejected: a section of `docs/SPRING_BOOT_GUIDE.md`, linked at the public repository. Round 5: "yes" | 9 |

Choices 17 to 22 came up in the reviews and in the answers of Round 4.
