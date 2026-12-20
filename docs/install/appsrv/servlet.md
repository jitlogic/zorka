---
layout: docs
title: "Generic Servlets"
short: "Servlet"
comment: "instrumenting non-standard servlet containers"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 20
doc-idx-3: 95
---
 
Available since `1.90.7-SNAPSHOT`.

Generic servlet monitoring can be used to instrument servlet containers that are not explicitly supported by Zorka.
It is on by default, as part of the Probe Group [http.server](../probes/http.server.md), and switched off together with
the whole group by `http.server.instrument = no`.

In servlet containers supported by the agent the container's Probe begins the request and the servlet runs inside it,
so each request still has one HTTP Span.

