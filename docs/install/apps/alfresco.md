---
layout: docs
title: "Monitoring Alfresco DMS"
short: "Alfresco"
comment: "Alfresco DMS v. 5.x"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 30
doc-idx-3: 10
---


Alfresco support provides additional instrumentations:

* `AF_BATCH` - batch processes (quartz); can be disabled by setting `alfresco.trace.batches` property to `no`;

* `AF_IMPORT` - bulk imports; can be disabled by setting `alfresco.trace.imports` property to `no`;

Each instrumentation provides both trace entry points and metrics (ZorkaStats) registered under object name 
`zorka:type=ZorkaStats,name=Alfresco` as `AF_BATCH` and `AF_IMPORT` attributes.


## Installing agent

Alfresco is distributed with Tomcat application server. In order to configure agent for Alfresco server, unpack zorka.zip 
in alfresco directory and then follow [Tomcat instructions](../appsrv/tomcat.md).

