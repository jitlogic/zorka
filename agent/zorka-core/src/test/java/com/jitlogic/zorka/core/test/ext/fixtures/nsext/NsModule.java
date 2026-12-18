package com.jitlogic.zorka.core.test.ext.fixtures.nsext;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ZabbixKey;

/** Zabbix Keys inside and outside the {@code nsext.} namespace, and one a built-in Module also has. */
public class NsModule extends AgentModule {

    public NsModule(ModuleContext ctx) {
        super(ctx);
    }

    @ZabbixKey("nsext.ok")
    public String ok() {
        return "ok";
    }

    @ZabbixKey("other.key")
    public String other() {
        return "other";
    }

    @ZabbixKey("nsext.shadow")
    public String shadow() {
        return "extension";
    }

    @ZabbixKey("zorka.version")
    public String version() {
        return "extension";
    }
}
