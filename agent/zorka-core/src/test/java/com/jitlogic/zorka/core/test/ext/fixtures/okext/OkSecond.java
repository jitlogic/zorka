package com.jitlogic.zorka.core.test.ext.fixtures.okext;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/** Second fixture Module: only a stop hook (shows the stop order). */
public class OkSecond extends AgentModule {

    public OkSecond(ModuleContext ctx) {
        super(ctx);
        ctx.onStop(() -> ctx.log().info("okext stop " + ctx.moduleId() + " on " + Thread.currentThread().getName()));
    }
}
