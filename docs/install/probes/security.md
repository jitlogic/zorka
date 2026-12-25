---
layout: docs
title: "Probe Group security"
short: "security"
comment: "Spring Security authentication, authorization, tokens and federated login"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 75
---

The Probe Group `security` records what Spring Security decided while serving a request: authentication outcomes,
authorization decisions, bearer-token validation (JWT and opaque tokens), and federated and token-issuing
authentication: OAuth2 login and token requests, Authorization Server grants, SAML2, CAS, Kerberos and WebAuthn. The
outcomes are attributes on the current Span (in the servlet filter chain the request's `http` server Span, for
method security the innermost open Span) and are counted in four metrics. The only Spans it opens are the `http` client
Spans of an OAuth2 token request and of a CAS ticket validation. Module `security` registers it; its
Module Triggers are `org.springframework.security` and `org.apereo.cas.client`, so it is created when the
application loads Spring Security (or list it in `modules`).

## Key and default

- Key `security.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `security.instrument = no` no Security Probe is registered and none of the four metrics is exported.
- The Probes and metrics work with the tracer off too (`tracer = no`); only the Spans and their attributes need the tracer. The two client Spans follow the options of the Probe Group `http.client`, such as `http.trace`. No data options and no obsolete keys.

## Libraries and Boot lines

- Library Spring Security 6.0 to 7.2: `spring-security-core` (authentication and authorization), `spring-security-config` (method-security authorization managers, the only `authorize` implementation on 6.4), `spring-security-oauth2-jose` (JWT decoder) and `spring-security-oauth2-resource-server` (opaque token introspection). Spring Security has no `javax` or `jakarta` type in the hooked methods, so one Probe serves every Boot line.
- Managed on every Boot line: 3.0 6.0.8, 3.1 6.1.9, 3.2 6.2.8, 3.3 6.3.10, 3.4 6.4.13, 3.5 6.5.11, 4.0 7.0.10, 4.1 7.1.4, 4.2 7.2.1. The e2e stack `web-servlet` runs form login, HTTP Basic, request and method authorization, a JWT and an opaque-token resource server.
- Federated authentication: `spring-security-oauth2-client` and `spring-security-saml2-service-provider` (OpenSAML 4 up to 6.5, OpenSAML 5 from 7.0) on every line; `spring-security-cas` (cas-client 4.x) and the Authorization Server from Boot 3.1; WebAuthn from Boot 3.4 (in `spring-security-web` on 3.4 and 3.5, in `spring-security-webauthn` on 4.x); `spring-security-kerberos-core` on Boot 4.x only. The e2e stack `web-servlet` runs OAuth2 client credentials, OIDC and SAML2 login against Keycloak, an in-app Authorization Server and a CAS login.

## Probes

- Probe `SECURITY_AUTHENTICATION`: hooks `org.springframework.security.authentication.AuthenticationManager#authenticate(Authentication)` in every implementing class (`ProviderManager`, `ObservationAuthenticationManager`, …), only the outermost call of a thread (re-entry guard `security.authentication`, so a `ProviderManager` asking its parent counts once); records the mechanism from the class name of the request token, the outcome and, for a failure, the exception class.
- Probe `SECURITY_AUTHORIZATION`: hooks `org.springframework.security.authorization.AuthorizationManager#check(Supplier, Object)` (6.0 to 6.5) and `#authorize(Supplier, Object)` (6.4 and later) side by side, in every implementing class, only the outermost call of a thread (re-entry guard `security.authorization`, so delegating and observation managers count once); records the decision from `isGranted()` of the result.
- Probe `SECURITY_TOKEN_JWT`: hooks `org.springframework.security.oauth2.jwt.JwtDecoder#decode(String)` (re-entry guard `security.token`); records type `jwt` and the outcome.
- Probe `SECURITY_TOKEN_OPAQUE`: hooks `org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector#introspect(String)` (re-entry guard `security.token`); records type `opaque` and the outcome.
- Probe `SECURITY_OAUTH2_TOKEN_CLIENT`: hooks `org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient#getTokenResponse` in every implementing class, as an outer client begin point (re-entry guard `http.client`); opens the one `http` client Span of the token request, with the grant type. The HTTP client beneath (`RestTemplate`, `RestClient`) adds the status and sends the trace headers, and opens no Span of its own.
- Probe `SECURITY_CAS_VALIDATE`: hooks `org.apereo.cas.client.validation.TicketValidator#validate(String, String)` in every implementing class, as an outer client begin point (re-entry guard `http.client`); opens the one `http` client Span of the validation call, records type `cas` and the outcome. A validator that calls no CAS server (`CasJWTTicketValidator`) opens no Span and only counts in the metric.
- Probe `SECURITY_KERBEROS_VALIDATE`: hooks `org.springframework.security.kerberos.authentication.KerberosTicketValidator#validateTicket(byte[])` (re-entry guard `security.token`); records type `kerberos` and the outcome.
- Probe `SECURITY_WEBAUTHN_REGISTER`: hooks `org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations#registerCredential` (re-entry guard `security.webauthn`); records the outcome of a credential registration.

## Trace Types and attributes

- No Trace Type of its own: the token request and the CAS validation are Spans of Trace Type `http` (`span.kind` = `CLIENT`, `url.full` without the query); all other attributes go on the current Span. With no Span on the thread only the metrics change. With several authentications in one request, the last one wins. Names are described in `install/common/names.md`.
- `security.authentication.mechanism`, from the exact class name of the request token (no class is loaded): `UsernamePasswordAuthenticationToken` gives `password` (form login and HTTP Basic alike, as in Spring's own observation tags; the Span's route tells them apart), `BearerTokenAuthenticationToken` gives `bearer`, `PreAuthenticatedAuthenticationToken` gives `pre_authenticated`, `RememberMeAuthenticationToken` gives `remember_me`, `OneTimeTokenAuthenticationToken` (6.4 and later) gives `one_time_token`, `AnonymousAuthenticationToken` gives `anonymous`, any other class gives `other`. Federated authentication:
    - `oauth2_login`: `OAuth2LoginAuthenticationToken` and the client's `OAuth2AuthorizationCodeAuthenticationToken` (OAuth2 and OIDC login);
    - `oauth2_client_authentication`: a client authenticating at the Authorization Server (`OAuth2ClientAuthenticationToken`);
    - `oauth2_authorization`: authorization requests, pushed authorization requests and consents;
    - `oauth2_authorization_code`, `oauth2_client_credentials`, `oauth2_refresh_token`, `oauth2_device_code`, `oauth2_token_exchange`: the Authorization Server's grants;
    - `oauth2_device_authorization` (device authorization, verification and consent), `oauth2_introspection`, `oauth2_revocation`;
    - `oidc`: the Authorization Server's user-info, client-registration and logout requests;
    - `saml2` (`Saml2AuthenticationToken`), `cas` (`CasServiceTicketAuthenticationToken`), `kerberos` (`KerberosServiceRequestToken`), `webauthn` (`WebAuthnAuthenticationRequestToken`).
- `security.authentication.outcome`: `success` (a result), `failure` (an exception) or `none` (no result); `security.authentication.failure_reason`: the exception class name of a failure, for example `org.springframework.security.authentication.BadCredentialsException`. An `OAuth2AuthenticationException` and a `Saml2AuthenticationException` give their protocol error code instead, for example `invalid_client` or `invalid_signature`, when it is one of Spring Security's `OAuth2ErrorCodes`, of RFC 8628 (`authorization_pending`, `slow_down`, `expired_token`) or of `Saml2ErrorCodes`; any other code gives the class name, so labels stay bounded. A bearer-token failure (`InvalidBearerTokenException`) keeps its class name.
- `security.oauth2.grant_type`: the grant type, on the current Span for an Authorization Server grant and on the client Span of a token request, for example `client_credentials` or `authorization_code`.
- `security.authorization.decision`: set only to `denied`, so a later grant in the same request never clears it. Granted, abstained (null result) and failed decisions only count in the metric.
- `security.token.type` (`jwt`, `opaque`, `kerberos`, or `cas` on the client Span of the validation) and `security.token.outcome`: `valid`, `invalid` (`BadJwtException`, `JwtValidationException` such as an expired token, `BadOpaqueTokenException` such as an inactive token, `TicketValidationException` and `InvalidProxyChainTicketValidationException` of CAS, `BadCredentialsException` of Kerberos; matched by exact class name) or `error` (any other exception, such as a failed JWK set fetch).
- The JWK set fetch of the JWT decoder and the call of the opaque token introspector are ordinary `http` client Spans (Probe Group `http.client`), children of the request's Span; Security adds nothing to them.
- `security.webauthn.registration.outcome`: `success` or `failure` (an exception) of a WebAuthn credential registration.
- A failed CAS validation: CAS puts the service ticket into its error texts, so the message of the exception thrown by `TicketValidator#validate` is stored nowhere, nor are the messages of its causes. The client Span has `error.type` and no `exception.message`. The Call Trees, in the client Span and in the server Span, hold the exception's class, stack trace and cause, without a message. The server Span leaves `exception.message` out too. The same holds for a wrapper of the exception (such as the `BadCredentialsException` of `CasAuthenticationProvider`), and for a failed HTTP call to the CAS server (a `RuntimeException` around an `IOException`, whose message may hold the whole URL, ticket included).

## Metrics

- Metric `security.authentication.duration` (seconds): Prometheus `security_authentication_duration_seconds` with label `security_authentication_mechanism`; failures are its errors, with `error_type` = `security.authentication.failure_reason` (exception class name or protocol error code). Zabbix keys `security.authentication.calls[{#MECHANISM}]`, `security.authentication.errors`, `security.authentication.time`, `security.authentication.max`, `security.authentication.avg1`, `security.authentication.avg5`, `security.authentication.avg15`, `security.authentication.threads` with the same argument, and `security.authentication.discovery`, LLD macro `{#MECHANISM}`. `security.authentication.threads` is not measured for this group and reads 0.
- Metric `security.authorization.decisions` (a counter of decisions): Prometheus `security_authorization_decisions_total` with label `security_authorization_decision` (`granted`, `denied`, `abstain`, `error`). Zabbix keys `security.authorization.count[{#DECISION}]` and `security.authorization.discovery`, LLD macro `{#DECISION}`.
- Metric `security.token.validation.duration` (seconds): Prometheus `security_token_validation_duration_seconds` with label `security_token_type` (`jwt`, `opaque`, `cas`, `kerberos`); invalid tokens and other failures are its errors, with `error_type` = the exception class name. Zabbix keys `security.token.calls[{#TYPE}]`, `security.token.errors`, `security.token.time`, `security.token.max`, `security.token.avg1`, `security.token.avg5`, `security.token.avg15`, `security.token.threads` with the same argument, and `security.token.discovery`, LLD macro `{#TYPE}`. `security.token.threads` is not measured for this group and reads 0.
- Metric `security.webauthn.registration.duration` (seconds): Prometheus `security_webauthn_registration_duration_seconds` without labels of its own; failures are its errors, with `error_type` = the exception class name. Zabbix keys `security.webauthn.calls[]`, `security.webauthn.errors[]`, `security.webauthn.time[]`, `security.webauthn.max[]`, `security.webauthn.avg1[]`, `security.webauthn.avg5[]`, `security.webauthn.avg15[]`, `security.webauthn.threads[]`, and `security.webauthn.discovery` (no macro, as there is no label). `security.webauthn.threads` is not measured for this group and reads 0.
- Token requests and CAS validations also count in `http.client.request.duration` (Zabbix family `http.client`), as every client call does.
- Missing arguments sum all series (`security.authentication.calls[]` counts every authentication). No label carries a principal, a token or a URL.

## Template

- File `templates/zabbix7/zorka_security.yaml`; templates `Zorka security` and `Zorka security active`; items with the totals of `security.authentication`, `security.authorization`, `security.token` and `security.webauthn`, and one discovery rule per family with every statistic per mechanism, decision and token type (the rule of `security.webauthn` has no item prototypes, as the metric has no labels).

## Limits

- Form login and HTTP Basic both report `password`: both send the same token class, and nothing else of the token is read. Spring Security LDAP authentication reports `password` too.
- Credentials, tokens, claims, principals, user names and method arguments are never read or recorded; the principal is not exported as `enduser.*`.
- A failed CAS validation is where a ticket could still reach a record, through an error message (see above):
    - With `security.instrument = no`, only the class name prefix `org.apereo.cas.client.validation.` in the default of [`tracer.exception.message.exclude`](../common/tracer.md) leaves messages out. It covers the CAS client's validation exceptions and their wrappers, but a failed HTTP call to the CAS server is a plain `RuntimeException`: it keeps its message, which for an HTTP error status holds the URL with the ticket. A value of the property without that prefix records the validation exceptions' messages too.
    - The agent remembers a bounded number of failed validations' exceptions; when it forgets them, again only the class name prefix applies. See [ai](ai.md), section Limits, for the bound.
    - An exception that the application makes itself with the text of the CAS error, and without the exception as its cause, keeps its message.
- Kerberos and WebAuthn are covered by unit tests on fakes only: there is no official KDC image, and WebAuthn needs an authenticator. OAuth2, OIDC, SAML2, the Authorization Server and CAS run in the e2e stack.
- SAML2 has no Probe of its own: `SECURITY_AUTHENTICATION` records its login (OpenSAML 4 and 5 alike). SAML2 login initiation and logout, OIDC user-info calls of the client, and WebAuthn option creation are not recorded separately.
- A token request or CAS validation made while another HTTP client call is open on the thread (an interceptor of `RestClient` that fetches a token) has no Span of its own: the token request records no grant type, and the CAS validation is missing from `security.token.validation.duration`. Made by a Spring `ClientHttpRequestInterceptor`, it changes neither `http.request.resend_count` nor the status of the outer call (see [http.client](http.client.md), section Limits).
- With several authentications in one Authorization Server request, the grant's outcome replaces the client authentication's on the Span; the metric counts both.
- Reactive Security (`ReactiveAuthenticationManager`, `ReactiveAuthorizationManager`, `ReactiveJwtDecoder`, `ReactiveOpaqueTokenIntrospector`, `ReactiveOAuth2AccessTokenResponseClient`) is not covered: its outcomes come through a `Mono`, which a Probe cannot observe without wrapping it.
- An outermost manager implemented as a lambda (a hidden class) is not seen; its delegates then record instead, if they are classes.
- The legacy `AccessDecisionManager` and `AbstractSecurityInterceptor`, Spring's authentication and authorization events, filter-chain timing, ACL, password encoders and Spring Session are not covered.
- The JWK set fetch is the client Span's: key fetch time inside `decode` is not timed separately, and Security puts no attribute on that Span.
- Unsupported backends: Kerberos KDC (no official image); see `docs/UNSUPPORTED_BACKENDS.md`.
