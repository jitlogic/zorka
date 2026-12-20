---
layout: docs
title: "LDAP monitoring"
short: "LDAP"
comment: "communication with LDAP services"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 10
doc-idx-3: 100
---

Module `ldap` provides means to monitor and trace LDAP client requests. It instruments standard LDAP client
built into Java platform. Note that lots of LDAP client libraries (eg. Spring LDAP) are implemented as wrappers for
built in LDAP client and can be monitored with Module `ldap` as well.

### Enabling LDAP monitoring

Module `ldap` is created automatically by its Module Triggers when the LDAP client classes are loaded. To create it
explicitly, add it to `modules` in `zorka.properties`, for example:

    modules = init, apache/tomcat, ldap

### Attributes, metrics and Zabbix keys

LDAP requests are Spans of Trace Type `db` with these attributes: `db.system.name` = `ldap`, `db.operation.name`
(`search`, `bind` or `connect`), `db.query.text` (the search filter), `ldap.base_dn` (the search base), `ldap.bind_dn`
(the name of a bind; never the password), `server.address` and `server.port` (of a connection).

The duration of each request is recorded in the metric `db.client.operation.duration` (the same metric as for SQL, with
`db.system.name` = `ldap`, no `db.namespace` and the `db.operation.name`); failed requests count as errors. Read it with
the Zabbix keys of the family `db.client`, for example `db.client.calls[ldap]`, `db.client.calls[ldap,,search]` and
`db.client.errors[ldap]`. The Zabbix 7.0 templates of the family are in
`templates/zabbix7/zorka_ldap.yaml`.

### Config options for LDAP monitoring

The following options are available:

* `ldap.trace = ${tracer}` - enables or disables tracing of LDAP requests;

* `ldap.trace.time = ${tracer.min.trace.time}` - minimum request execution time requred to submit trace of LDAP request
(note that if LDAP request is part of another trace (eg. HTTP) that will be submitted anyway, information about request
will be submitted as part of another trace.


