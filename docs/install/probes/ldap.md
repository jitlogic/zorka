---
layout: docs
title: "Probe Group ldap"
short: "ldap"
comment: "JNDI LDAP, Spring LDAP and the UnboundID LDAP SDK"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 40
---

The Probe Group `ldap` traces and counts LDAP client operations: one `db` Span per logical operation, with its
operation name, bind outcome and result count. Three Modules register its Probes: `ldap` (the LDAP client built into
the JDK, JNDI), `ldap/spring` (Spring LDAP) and `libs/unboundid` (the UnboundID LDAP SDK). Each is created by its
Module Trigger when the library's classes are loaded, or listed in `modules`, for example
`modules = init, ldap, ldap/spring`.

All Probes of the group share the re-entry guard `ldap`: the outermost LDAP call on a thread opens the Span and
records the metric, and the calls it makes inside are not counted again. For example `LdapTemplate.search` →
`ContextSource.getContext` → JNDI `InitialDirContext.search` is one Span, named `search`.

## Key and default

- Key `ldap.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `ldap.instrument = no` no LDAP Probe is registered and the metric of the group is not exported.
- Tracing follows `tracer`. Data option: `ldap.trace.time` (minimum operation time of a trace, default `tracer.min.trace.time`; an operation inside another trace is part of it anyway).
- Replaces the obsolete key `ldap.trace`: the agent logs one warning and ignores it; use `ldap.instrument`.

## Libraries and Boot lines

- Library JNDI LDAP (`javax.naming.directory`, `com.sun.jndi.ldap`) of JDK 8 to 25; it has no `jakarta` twin.
- Library Spring LDAP (`org.springframework.ldap:spring-ldap-core`), versions 3.0 to 4.2: `LdapTemplate`, `SpringSecurityLdapTemplate` and every other implementation of `LdapOperations`.
- Library UnboundID LDAP SDK (`com.unboundid:unboundid-ldapsdk`), versions 6.x and 7.x.
- Boot lines 3.0, 3.5, 4.0 and 4.2: Spring LDAP and UnboundID are managed by the Boot line (`spring-boot-starter-data-ldap`); the e2e stack is the `web-servlet` app with its embedded UnboundID server.

## Probes

- Probe `SPRING_LDAP_SEARCH` (Module `ldap/spring`): hooks the forms that return a value of `org.springframework.ldap.core.LdapOperations#search` and `#searchForObject` with `(String or Name base, String filter, …)` and `#find(Name, Filter, …)`, on any implementation; records the method name as the operation, the search base, the sanitised filter and the number of entries of a `List` result.
- Probe `SPRING_LDAP_SEARCH_VOID` (Module `ldap/spring`): hooks the `void` forms of `org.springframework.ldap.core.LdapOperations#search` with `(String or Name base, String filter, …)` (those with a callback handler); records what `SPRING_LDAP_SEARCH` records, without a result.
- Probe `SPRING_LDAP_OP` (Module `ldap/spring`): hooks the methods that return a value among every other method of `org.springframework.ldap.core.LdapOperations` (`lookup`, `lookupContext`, `list`, `listBindings`, `bind`, `unbind`, `rebind`, `rename`, `modifyAttributes`, `authenticate`, `searchForContext`, `searchForStream`, `findOne`, `findAll`, `findForStream`, `findByDn`, `create`, `update`, `delete`, `executeReadOnly`, `executeReadWrite`) and the `search`, `searchForObject` and `find` forms that start with an `LdapQuery` or a `SearchExecutor`; records the method name as the operation, for the search methods the base and sanitised filter of an `LdapQuery` and the size of a `List` result, and `authenticate` returning `false` as a failed bind.
- Probe `SPRING_LDAP_OP_VOID` (Module `ldap/spring`): hooks the `void` methods among those of `SPRING_LDAP_OP` (for example `bind`, `unbind`, `modifyAttributes`, `create`, `update`, `delete`, `authenticate(LdapQuery, String)` and the callback-handler forms of `search` and `list`); records what `SPRING_LDAP_OP` records, without a result.
- Probe `SPRING_LDAP_BIND` (Module `ldap/spring`): hooks `org.springframework.ldap.core.ContextSource#getContext(String, String)`; records operation `bind` and its outcome, never the principal or the credentials.
- Probe `LDAP_SEARCH` (Module `ldap`): hooks all eight overloads of `javax.naming.directory.InitialDirContext#search`; records operation `search`, the search base and, when the filter argument is a `String`, the sanitised filter. Filter arguments and matching attributes are never read.
- Probe `LDAP_BIND` (Module `ldap`): hooks `com.sun.jndi.ldap.LdapCtxFactory#getInitialContext(Hashtable)`, the LDAP connect and bind of `new InitialDirContext(env)`; records operation `bind`, the server of the first URL of `java.naming.provider.url` (no other key of the environment is read) and the bind outcome.
- Probe `UNBOUNDID_CONNECT` (Module `libs/unboundid`): hooks `com.unboundid.ldap.sdk.LDAPConnection#connect(String, InetAddress, int, int)`, where every public `connect` ends; records operation `connect` and the server.
- Probe `UNBOUNDID_BIND` (Module `libs/unboundid`): hooks `com.unboundid.ldap.sdk.LDAPConnection#bind(BindRequest)`; records operation `bind`, the connected server, the result code and the outcome, never the bind DN or the password.
- Probe `UNBOUNDID_SEARCH` (Module `libs/unboundid`): hooks `com.unboundid.ldap.sdk.LDAPConnection#search(SearchRequest)`; records operation `search`, the connected server, the base, the sanitised filter, the result code and the entry count.

## Trace Types and attributes

- Trace Type `db`; technology attribute `db.system.name` (always `ldap`); attribute `db.operation.name` (the operation above). Names are described in `install/common/names.md`.
- Attribute `db.query.text`: the search filter, sanitised: every assertion value of an equality, approx, `>=`, `<=`, substring or extensible match becomes `?`, and so do JNDI placeholders like `{0}`; a presence test `(attr=*)` stays; attribute names, `:dn` and matching rules stay. For example `(&(objectClass=person)(|(uid=jdoe)(cn=Jo*n*)))` becomes `(&(objectClass=?)(|(uid=?)(cn=?)))`. A malformed filter is left out. It is taken from the `String` filter argument, from `LdapQuery.filter().encode()`, from `Filter.encode()` or from UnboundID's `SearchRequest.getFilter()`; it is absent for searches by matching attributes and for every other operation.
- Attribute `ldap.base_dn`: the search base, on search operations only. The DNs of lookups, binds, modifications, renames and `authenticate` are never recorded, nor are entity contents, attribute values or credentials.
- Attributes `server.address` and `server.port`: the arguments of an UnboundID connect, the connected server of an UnboundID bind or search, the first URL of `java.naming.provider.url` of a JNDI bind (port 389 for `ldap`, 636 for `ldaps` when the URL names none).
- Attribute `db.response.returned_rows`: the entry count of an UnboundID search, or the size of a `List` returned by a Spring LDAP search method.
- Attribute `db.response.status_code`: the LDAP result code (for example `0`, or `49` for invalid credentials) of an UnboundID bind or search, or of the `LDAPException` it throws.
- Attribute `error.type` on a failed operation: `invalid_credentials` for a failed bind (LDAP result 49, `javax.naming.AuthenticationException`, Spring LDAP `org.springframework.ldap.AuthenticationException` or a subclass, or `authenticate` returning `false`, which marks the Span and the metric record as an error without an exception); otherwise the class name of the exception.

## Metrics

- Metric `db.client.operation.duration` (seconds, per operation; shared with the Probe Group `jdbc`): Prometheus `db_client_operation_duration_seconds` with labels `db_system_name` (`ldap`), `db_operation_name`, `server_address` (the LDAP server host: always on an UnboundID connect; on an UnboundID bind or search and a JNDI bind only when tracing is on (`tracer`), so the series of these operations carry it or not with that switch; never on a JNDI search or a Spring LDAP operation; no `db_namespace` or `db_collection_name` for LDAP) and `error_type` for failed operations; the metric's labels are `db.system.name`, `db.namespace`, `db.operation.name`, `db.collection.name`, `server.address`, in this order; Zabbix keys `db.client.calls[ldap,,{operation}]`, `db.client.errors[ldap,,{operation}]`, `db.client.time`, `db.client.max`, `db.client.avg1`, `db.client.avg5`, `db.client.avg15`, `db.client.threads`, the totals `db.client.calls[ldap]` and `db.client.errors[ldap]`, and `db.client.discovery[]`, LLD macros `{#DB_SYSTEM_NAME}`, `{#DB_NAMESPACE}`, `{#DB_OPERATION_NAME}`, `{#DB_COLLECTION_NAME}`, `{#SERVER_ADDRESS}`; `db.client.calls[ldap,,connect,,ldap.example.com]` reads one server, missing trailing arguments mean any. `db.client.threads` is not measured for this group and reads 0.
- Failed binds count under `db.client.errors[ldap,,bind]`, failed Spring LDAP `authenticate` calls under `db.client.errors[ldap,,authenticate]`.

## Template

- File `templates/zabbix7/zorka_db.yaml`; templates `Zorka db` and `Zorka db active`; items and discovery of the family `db.client` (calls, errors and times per system, namespace, operation, collection and server), shared by every database Module.

## Limits

- Not covered: Spring LDAP Spans carry no server address (the template does not expose it); JNDI searches have no row count (they return a lazy `NamingEnumeration`); JNDI operations other than search and the initial connect and bind (`lookup`, `modifyAttributes`, … on `InitialDirContext`); UnboundID add, modify, delete, compare and modify-DN operations; connection pool gauges, paging and referrals.
- Spring Security LDAP authentication outcomes are not reported here; this group records only the LDAP bind Spans beneath them. Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
