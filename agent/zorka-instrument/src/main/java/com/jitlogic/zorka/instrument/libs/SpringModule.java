package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/**
 * Module {@code libs/spring}: Spring 5, 6 and 7 hooks are always registered ({@code libs/spring5}); the key
 * {@code spring.version}, which used to choose the Spring version, is obsolete and only warned about.
 */
public class SpringModule extends AgentModule {

    public SpringModule(ModuleContext ctx) {
        super(ctx);
        ctx.config().obsolete("spring.version", "Spring 5, 6 and 7 hooks are always registered");
        ctx.require(Spring5Module.class);
    }
}
