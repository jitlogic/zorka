<!-- Probe Group page template: copy to docs/install/probes/{group}.md and delete this line. -->
---
layout: docs
title: "Probe Group {group}"
short: "{group}"
comment: "{libraries}"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 10
---

Replace every `{name}` placeholder and every example bullet. Write placeholders as `{name}`, never as angle brackets
outside code spans. Use only headings and bullet lists (no tables, ordered lists or blockquotes). Name
`install/common/names.md` and `docs/UNSUPPORTED_BACKENDS.md` as code; do not link to them. Keep wildcards and names
with double underscores inside code spans.

## Key and default

- Say which key switches the group, its default, whether it is optional, and which options and obsolete keys belong to it.
- Key `{group}.instrument`, default {true or false}; optional: {yes or no}, so `instrument.optional` applies: {yes or no}. Data options: `{group}.{option}` ({meaning}, default {value}). Replaces the obsolete key `{old.key}`: {what happens to it}.

## Libraries and Boot lines

- List the libraries with their version ranges, and the Boot lines where the group is managed or paired with a version table. Write "no e2e stack" where that applies.
- Library {name}, versions {from} to {to} (`javax` up to {version}, `jakarta` from {version}). Boot line {name}: {managed or paired with the version table}.

## Probes

- One bullet per Probe: its name, the hooked class and method under `javax` and under `jakarta`, and what it records.
- Probe `{Probe}`: hooks `javax.{package}.{Class}#{method}` and `jakarta.{package}.{Class}#{method}`; records {what it records}.

## Trace Types and attributes

- Give the Trace Type, the technology attribute and the other attributes, with names from `install/common/names.md`.
- Trace Type `{type}`; technology attribute `{attribute}`; attributes `{attribute}` ({when it is set}).

## Metrics

- For each metric give its OpenTelemetry name, its Prometheus name with labels, and its Zabbix family keys and LLD macros.
- A call metric also has the Zabbix key `{family}.threads` (peak calls in flight). Unless the Probe has `callEnter`, write: "`{family}.threads` is not measured for this group and reads 0."
- Metric `{otel.metric.name}`: Prometheus `{prometheus_metric_name}` with labels `{label}`; Zabbix keys `{zabbix.key[{macro}]}`, LLD macros `{#MACRO}`.

## Template

- Give the Zabbix template file `templates/zabbix7/zorka_{group}.yaml` (dots in the group name become `_`) and the template names `Zorka {group}` and `Zorka {group} active`.
- File `templates/zabbix7/zorka_{group}.yaml`; templates `Zorka {group}` and `Zorka {group} active`; items {what they show}.

## Limits

- Say what the group does not cover, and which backends are unsupported; name `docs/UNSUPPORTED_BACKENDS.md` as code.
- Not covered: {what is missing and why}. Unsupported backends: {backend}, see `docs/UNSUPPORTED_BACKENDS.md`.
