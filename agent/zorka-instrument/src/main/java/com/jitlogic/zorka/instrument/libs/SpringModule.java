package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/**
 * Spring version switch (Module {@code libs/spring}): {@code spring.version} 5 (default) loads {@code libs/spring5}.
 * Any other value, including the 3 that loaded the {@code spring3} script before, only logs a warning.
 */
public class SpringModule extends AgentModule {

    public SpringModule(ModuleContext ctx) {
        super(ctx);
        String version = ctx.config().string("spring.version", "5").trim();
        int v;
        try {
            v = Integer.parseInt(version);
        } catch (NumberFormatException e) {
            v = -1;
        }
        if (v == 5) {
            ctx.log().info("Configuring for Spring 5.x");
            ctx.require(Spring5Module.class);
        } else {
            ctx.log().warn("spring.version=" + version + " not supported, Spring instrumentation disabled");
        }
    }
}
