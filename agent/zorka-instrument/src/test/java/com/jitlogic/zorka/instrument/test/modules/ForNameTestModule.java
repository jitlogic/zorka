package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/** Breaks the class loading rule: looks an application class up by name (a failed lookup is ignored). */
public class ForNameTestModule extends AgentModule {

    public ForNameTestModule(ModuleContext ctx) {
        super(ctx);
        try {
            Class.forName("com.example.fakeapp.FakeAppClass");
        } catch (ClassNotFoundException e) {
            // the recording class loader noted the request
        }
    }
}
