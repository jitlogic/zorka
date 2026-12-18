package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.agent.InitModule;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.MetricsModule;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.apache.CamelModule;
import com.jitlogic.zorka.instrument.apache.CatalinaModule;
import com.jitlogic.zorka.instrument.apache.TomcatModule;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.lang.ClojureModule;
import com.jitlogic.zorka.instrument.lang.GroovyModule;
import com.jitlogic.zorka.instrument.ldap.LdapModule;
import com.jitlogic.zorka.instrument.libs.HystrixModule;
import com.jitlogic.zorka.instrument.libs.QuartzModule;
import com.jitlogic.zorka.instrument.libs.UnboundidModule;

/**
 * Catalog of the Modules built into the agent. {@code AgentMain} passes it to {@code AgentInstance}.
 *
 * <p>An entry is one line, sorted by id: {@code ModuleCatalog.entry("<id>", "<Module class FQN>",
 * ctx -> new X(ctx), "<trigger>"...)}. The factory is a lambda (not {@code X::new}) so that {@code X} loads only
 * when the Module is created.</p>
 */
public final class BuiltinModules {

    private BuiltinModules() {
    }

    /** @return the built-in catalog; entries are listed in {@link ModuleCatalog#of} below */
    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            // entries go here, one per line, sorted by id
            ModuleCatalog.entry("apache/camel", "com.jitlogic.zorka.instrument.apache.CamelModule", ctx -> new CamelModule(ctx), "org.apache.camel"),
            ModuleCatalog.entry("apache/catalina", "com.jitlogic.zorka.instrument.apache.CatalinaModule", ctx -> new CatalinaModule(ctx), "org.apache.catalina", "org.apache.coyote"),
            ModuleCatalog.entry("apache/tomcat", "com.jitlogic.zorka.instrument.apache.TomcatModule", ctx -> new TomcatModule(ctx), "org.apache.tomcat"),
            ModuleCatalog.entry("http", "com.jitlogic.zorka.instrument.http.HttpModule", ctx -> new HttpModule(ctx), "javax.servlet"),
            ModuleCatalog.entry("init", "com.jitlogic.zorka.instrument.agent.InitModule", ctx -> new InitModule(ctx)),
            ModuleCatalog.entry("jvm", "com.jitlogic.zorka.instrument.agent.JvmModule", ctx -> new JvmModule(ctx)),
            ModuleCatalog.entry("lang/clojure", "com.jitlogic.zorka.instrument.lang.ClojureModule", ctx -> new ClojureModule(ctx), "clojure"),
            ModuleCatalog.entry("lang/groovy", "com.jitlogic.zorka.instrument.lang.GroovyModule", ctx -> new GroovyModule(ctx), "groovy", "org.codehaus.groovy"),
            ModuleCatalog.entry("ldap", "com.jitlogic.zorka.instrument.ldap.LdapModule", ctx -> new LdapModule(ctx), "javax.naming.directory.InitialDirContext", "javax.naming.spi.NamingManager"),
            ModuleCatalog.entry("libs/hystrix", "com.jitlogic.zorka.instrument.libs.HystrixModule", ctx -> new HystrixModule(ctx), "com.netflix.hystrix"),
            ModuleCatalog.entry("libs/quartz", "com.jitlogic.zorka.instrument.libs.QuartzModule", ctx -> new QuartzModule(ctx), "org.quartz"),
            ModuleCatalog.entry("libs/unboundid", "com.jitlogic.zorka.instrument.libs.UnboundidModule", ctx -> new UnboundidModule(ctx), "com.unboundid.ldap"),
            ModuleCatalog.entry("metrics", "com.jitlogic.zorka.instrument.agent.MetricsModule", ctx -> new MetricsModule(ctx)),
            ModuleCatalog.entry("tracer", "com.jitlogic.zorka.instrument.agent.TracerModule", ctx -> new TracerModule(ctx)),
            ModuleCatalog.entry("zabbix", "com.jitlogic.zorka.instrument.agent.ZabbixModule", ctx -> new ZabbixModule(ctx))
        );
    }
}
