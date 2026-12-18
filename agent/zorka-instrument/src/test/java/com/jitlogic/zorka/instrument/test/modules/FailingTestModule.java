package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/** Its constructor throws. */
public class FailingTestModule extends AgentModule {

    public FailingTestModule(ModuleContext ctx) {
        super(ctx);
        throw new IllegalStateException("FailingTestModule: constructor fails");
    }
}
