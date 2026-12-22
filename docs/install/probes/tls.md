---
layout: docs
title: "Probe Group tls"
short: "tls"
comment: "Spring Boot SSL bundles"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 90
---

The Probe Group `tls` exports one gauge, the days until the certificates of each Spring Boot SSL bundle expire, so a
certificate that is about to lapse raises a Zabbix trigger before clients start failing. Module `libs/sslbundle`
registers it; its Module Trigger is `org.springframework.boot.ssl.`, so it is created when the application loads Boot's
SSL bundle classes (or list it in `modules`).

## Key and default

- Key `tls.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `tls.instrument = no` no Probe is registered and the gauge is not exported to Prometheus or Zabbix. No data options and no obsolete keys.

## Libraries and Boot lines

- Library Spring Boot (`org.springframework.boot:spring-boot`) 3.1 and later: `org.springframework.boot.ssl.SslBundleRegistry` has `registerBundle` from 3.1 and `updateBundle` from 3.2. Boot 3.0 has no SSL bundles, so the group has nothing to hook there. There is no `javax` or `jakarta` package in these classes.
- Boot lines 3.1 to 4.2: managed (the bundles are part of Boot itself).

## Probes

- Probe `SSL_BUNDLE`: hooks, at return, `registerBundle(String, SslBundle)` and `updateBundle(String, SslBundle)` of every implementation of `org.springframework.boot.ssl.SslBundleRegistry`; it only remembers the bundle under its name (weakly: the bundle is never kept alive), and a later `updateBundle` of the same name replaces it. No store is read on the application thread, so a registry call is not slowed.

## Trace Types and attributes

- No Span and no Trace Type. The gauge label is `tls.bundle.name`, described in `install/common/names.md`.

## Metrics

- Metric `tls.certificate.expiry` (days, a gauge): Prometheus `tls_certificate_expiry_days` with label `tls_bundle_name`; Zabbix keys `tls.expiry.value[{#NAME}]` and `tls.expiry.discovery`, LLD macro `{#NAME}`.
- The value is the earliest `notAfter` over all X509 certificates of the bundle's key store (every alias, whole certificate chains, a trusted certificate entry as itself), as whole days from now, rounded down: a certificate that expires in 29.5 days reads 29, and the value is negative once it has expired. The key store is read at the first collection after the registry call (every `metrics.interval`, on the collector thread) and counted down on each collection; a key store that was read is not read again, while a bundle without a key store or one whose key store cannot be read is tried again every 30 collection cycles. `updateBundle` makes a new read of the new bundle at the next collection.
- A bundle without a key store (a bundle of trust material only), a key store without X509 certificates, or a key store that cannot be read has no series; so has a bundle that was garbage collected. Trust stores are not read: a CA set carries many long-lived and expired roots.

## Template

- File `templates/zabbix7/zorka_tls.yaml`; templates `Zorka tls` and `Zorka tls active`; the item `tls.expiry.value[]`, which is the sum of the days of all bundles (a key without arguments sums its series) and so is meaningful only with one bundle, and discovery `tls.expiry.discovery[]` by bundle with an item prototype for the days and trigger prototypes: warning below 30 days, high below 7 days.

## Limits

- Not covered: certificates in trust stores, client certificates outside Boot SSL bundles, the certificate a server actually presents, TLS handshake timing, and bundles an application builds without registering them with the `SslBundleRegistry`. A key store that Boot loads lazily (a PEM bundle) is built at the first collection, on the agent's collector thread, if no application thread has built it before; that thread has no context class loader, so Spring resolves `classpath:` locations with its own class loader, which sees the resources of the application's jar. Resources that only another class loader sees are not found there: such a bundle shows no series until an application thread has built its key store.
- Unsupported backends: see `docs/UNSUPPORTED_BACKENDS.md`.
