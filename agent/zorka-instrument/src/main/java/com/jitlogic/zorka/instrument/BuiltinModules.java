package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.agent.InitModule;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.MetricsModule;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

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
            ModuleCatalog.entry("init", "com.jitlogic.zorka.instrument.agent.InitModule", ctx -> new InitModule(ctx)),
            ModuleCatalog.entry("jvm", "com.jitlogic.zorka.instrument.agent.JvmModule", ctx -> new JvmModule(ctx)),
            ModuleCatalog.entry("metrics", "com.jitlogic.zorka.instrument.agent.MetricsModule", ctx -> new MetricsModule(ctx)),
            ModuleCatalog.entry("tracer", "com.jitlogic.zorka.instrument.agent.TracerModule", ctx -> new TracerModule(ctx)),
            ModuleCatalog.entry("zabbix", "com.jitlogic.zorka.instrument.agent.ZabbixModule", ctx -> new ZabbixModule(ctx))
        );
    }
}
