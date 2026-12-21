---
layout: docs
title: "Probe Group security"
short: "security"
comment: "Spring Security authentication, authorization and bearer tokens"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 75
---

The Probe Group `security` records what Spring Security decided while serving a request: authentication outcomes,
authorization decisions and bearer-token validation (JWT and opaque tokens). It never opens a Span of its own: the
outcomes are attributes on the current Span (in the servlet filter chain the request's `http` server Span, for
method security the innermost open Span) and are counted in three metrics. Module `security` registers it; its
Module Triggers are `org.springframework.security` and `org.apereo.cas.client`, so it is created when the
application loads Spring Security (or list it in `modules`).

## Key and default

- Key `security.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `security.instrument = no` no Security Probe is registered and none of the three metrics is exported.
- The Probes and metrics work with the tracer off too (`tracer = no`); only the Span attributes need the tracer. No data options and no obsolete keys.

## Libraries and Boot lines

- Library Spring Security 6.0 to 7.2: `spring-security-core` (authentication and authorization), `spring-security-config` (method-security authorization managers, the only `authorize` implementation on 6.4), `spring-security-oauth2-jose` (JWT decoder) and `spring-security-oauth2-resource-server` (opaque token introspection). Spring Security has no `javax` or `jakarta` type in the hooked methods, so one Probe serves every Boot line.
- Managed on every Boot line: 3.0 6.0.8, 3.1 6.1.9, 3.2 6.2.8, 3.3 6.3.10, 3.4 6.4.13, 3.5 6.5.11, 4.0 7.0.10, 4.1 7.1.4, 4.2 7.2.1. The e2e stack `web-servlet` runs form login, HTTP Basic, request and method authorization, a JWT and an opaque-token resource server.

## Probes

- Probe `SECURITY_AUTHENTICATION`: hooks `org.springframework.security.authentication.AuthenticationManager#authenticate(Authentication)` in every implementing class (`ProviderManager`, `ObservationAuthenticationManager`, …), only the outermost call of a thread (re-entry guard `security.authentication`, so a `ProviderManager` asking its parent counts once); records the mechanism from the class name of the request token, the outcome and, for a failure, the exception class.
- Probe `SECURITY_AUTHORIZATION`: hooks `org.springframework.security.authorization.AuthorizationManager#check(Supplier, Object)` (6.0 to 6.5) and `#authorize(Supplier, Object)` (6.4 and later) side by side, in every implementing class, only the outermost call of a thread (re-entry guard `security.authorization`, so delegating and observation managers count once); records the decision from `isGranted()` of the result.
- Probe `SECURITY_TOKEN_JWT`: hooks `org.springframework.security.oauth2.jwt.JwtDecoder#decode(String)` (re-entry guard `security.token`); records type `jwt` and the outcome.
- Probe `SECURITY_TOKEN_OPAQUE`: hooks `org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector#introspect(String)` (re-entry guard `security.token`); records type `opaque` and the outcome.

## Trace Types and attributes

- No Trace Type of its own: the attributes go on the current Span. With no Span on the thread only the metrics change. With several authentications in one request, the last one wins. Names are described in `install/common/names.md`.
- `security.authentication.mechanism`, from the exact class name of the request token (no class is loaded): `UsernamePasswordAuthenticationToken` gives `password` (form login and HTTP Basic alike, as in Spring's own observation tags; the Span's route tells them apart), `BearerTokenAuthenticationToken` gives `bearer`, `PreAuthenticatedAuthenticationToken` gives `pre_authenticated`, `RememberMeAuthenticationToken` gives `remember_me`, `OneTimeTokenAuthenticationToken` (6.4 and later) gives `one_time_token`, `AnonymousAuthenticationToken` gives `anonymous`, any other class gives `other`.
- `security.authentication.outcome`: `success` (a result), `failure` (an exception) or `none` (no result); `security.authentication.failure_reason`: the exception class name of a failure, for example `org.springframework.security.authentication.BadCredentialsException`.
- `security.authorization.decision`: set only to `denied`, so a later grant in the same request never clears it. Granted, abstained (null result) and failed decisions only count in the metric.
- `security.token.type` (`jwt` or `opaque`) and `security.token.outcome`: `valid`, `invalid` (`BadJwtException`, `JwtValidationException` such as an expired token, `BadOpaqueTokenException` such as an inactive token; matched by exact class name) or `error` (any other exception, such as a failed JWK set fetch).
- The JWK set fetch of the JWT decoder and the call of the opaque token introspector are ordinary `http` client Spans (Probe Group `http.client`), children of the request's Span; Security adds nothing to them.

## Metrics

- Metric `security.authentication.duration` (seconds): Prometheus `security_authentication_duration_seconds` with label `security_authentication_mechanism`; failures are its errors, with `error_type` = the exception class name. Zabbix keys `security.authentication.calls[{#MECHANISM}]`, `security.authentication.errors`, `security.authentication.time`, `security.authentication.max`, `security.authentication.avg1`, `security.authentication.avg5`, `security.authentication.avg15`, `security.authentication.threads` with the same argument, and `security.authentication.discovery`, LLD macro `{#MECHANISM}`.
- Metric `security.authorization.decisions` (a counter of decisions): Prometheus `security_authorization_decisions_total` with label `security_authorization_decision` (`granted`, `denied`, `abstain`, `error`). Zabbix keys `security.authorization.count[{#DECISION}]` and `security.authorization.discovery`, LLD macro `{#DECISION}`.
- Metric `security.token.validation.duration` (seconds): Prometheus `security_token_validation_duration_seconds` with label `security_token_type`; invalid tokens and other failures are its errors, with `error_type` = the exception class name. Zabbix keys `security.token.calls[{#TYPE}]`, `security.token.errors`, `security.token.time`, `security.token.max`, `security.token.avg1`, `security.token.avg5`, `security.token.avg15`, `security.token.threads` with the same argument, and `security.token.discovery`, LLD macro `{#TYPE}`.
- Missing arguments sum all series (`security.authentication.calls[]` counts every authentication). No label carries a principal, a token or a URL.

## Template

- File `templates/zabbix7/zorka_security.yaml`; templates `Zorka security` and `Zorka security active`; items with the totals of `security.authentication`, `security.authorization` and `security.token`, and one discovery rule per family with every statistic per mechanism, decision and token type.

## Limits

- Form login and HTTP Basic both report `password`: both send the same token class, and nothing else of the token is read. Spring Security LDAP authentication reports `password` too.
- Credentials, tokens, claims, principals, user names and method arguments are never read or recorded; the principal is not exported as `enduser.*`.
- Reactive Security (`ReactiveAuthenticationManager`, `ReactiveAuthorizationManager`, `ReactiveJwtDecoder`, `ReactiveOpaqueTokenIntrospector`) is not covered: its outcomes come through a `Mono`, which a Probe cannot observe without wrapping it.
- An outermost manager implemented as a lambda (a hidden class) is not seen; its delegates then record instead, if they are classes.
- The legacy `AccessDecisionManager` and `AbstractSecurityInterceptor`, Spring's authentication and authorization events, filter-chain timing, ACL, password encoders and Spring Session are not covered.
- The JWK set fetch is the client Span's: key fetch time inside `decode` is not timed separately, and Security puts no attribute on that Span.
- Unsupported backends: none; see `docs/UNSUPPORTED_BACKENDS.md`.
