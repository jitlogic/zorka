package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;

/** Registers one spy definition and one tracer matcher; uses application class names only. */
public class GoodTestModule extends AgentModule {

    public GoodTestModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        spy.add(spy.instrument("TEST_GOOD")
            .onEnter(spy.fetchArg("A", 0))
            .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "run")));
        ctx.tracer().exclude("com.example.fakeapp.**");
    }
}
