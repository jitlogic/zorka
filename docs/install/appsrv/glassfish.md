---
layout: docs
title: "Glassfish AS"
short: "Glassfish"
comment: "4.x"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 20
doc-idx-3: 70
---

GlassFish is a reference J2EE implementation. It uses OSGi for modularity and Grizzly as web container. Both
[HTTP](../common/http.md) and [EJB](../probes/ejb.md). There is also partial support for GlassFish default
[REST](../probes/jaxrs.md) implementation. All common things, eg. [SQL](../common/sql.md), [JMS](../common/jms.md)
or [LDAP](../probes/ldap.md) are available as soon as proper Modules are created (automatically, or listed in `modules` in `zorka.properties`).

Zorka has been tested on GlassFish 4.0. It might require additional tweaks for previous versions.

### Agent Installation

Single server, single domain is the easiest installation scenario:

* unpack [zorka binary distribution](https://github.com/jitlogic/zorka/releases) in glassfish instance directory `${com.sun.aas.instanceRoot}/zorka`;

* add the following entry to `${com.sun.aas.instanceRoot}/config/server.policy` file:


    // Zorka agent permissions
    grant codeBase "file:${com.sun.aas.instanceRoot}/zorka/-" {
        permission java.security.AllPermission;
    };


* in add the following JVM options to `java-config` nodes in `${com.sun.aas.instanceRoot}/config/default.xml` (second
option is needed only when JDK7 is used):


    <jvm-options>-javaagent:${com.sun.aas.instanceRoot}/zorka/zorka.jar=${com.sun.aas.instanceRoot}/zorka</jvm-options>
    <jvm-options>-XX:-UseSplitVerifier</jvm-options>


* add agent packages to OSGI boot delegation path (either in `${com.sun.aas.instanceRoot}/config/osgi.properties` or
in `${com.sun.aas.installRoot}/config/osgi.properties` - instance root file has higher priority):


    org.osgi.framework.bootdelegation=${eclipselink.bootdelegation}, \
      com.sun.btrace, com.sun.btrace.*, \
      org.netbeans.lib.profiler, org.netbeans.lib.profiler.*, \
      com.jitlogic.zorka.core.spy, com.jitlogic.zorka.core.spy.*


* start (or restart) server instance;


    cd $GLASSFISH_HOME
    ./asadmin stop-domain ; ./asadmin start-domain


In case of multi-instance domain, each instance needs to have its own zorka directory, configured in an independent
manner.

HTTP instrumentation for embedded Grizzly servlet container can be explicitly disabled by adding 
`http.server.instrument = no` in `zorka.properties`; the key `http.instrument.grizzly` is obsolete and ignored (the agent logs
one warning when it is set).
