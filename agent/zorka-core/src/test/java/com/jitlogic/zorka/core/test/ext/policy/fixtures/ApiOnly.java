package com.jitlogic.zorka.core.test.ext.policy.fixtures;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.SpyProcessor;

import java.util.HashMap;
import java.util.Map;

/** Uses only zorka-api and JDK types (including a lambda). */
public class ApiOnly extends AgentModule {

    public ApiOnly(ModuleContext ctx) {
        super(ctx);
    }

    public SpyProcessor processor() {
        return rec -> {
            Map<String, Object> out = new HashMap<String, Object>(rec);
            out.put("seen", Boolean.TRUE);
            return out;
        };
    }
}
