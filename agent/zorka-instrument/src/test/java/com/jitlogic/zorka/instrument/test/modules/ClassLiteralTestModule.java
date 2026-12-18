package com.jitlogic.zorka.instrument.test.modules;

import com.example.fakeapp.FakeAppClass;
import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/** Breaks the class loading rule: uses a class literal of an application class. */
public class ClassLiteralTestModule extends AgentModule {

    private final Class<?> type = FakeAppClass.class;

    public ClassLiteralTestModule(ModuleContext ctx) {
        super(ctx);
    }

    public Class<?> type() {
        return type;
    }
}
