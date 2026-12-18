package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/** Self-test Module of the parity harness; its script is {@code paritytest/sample.bsh}. */
public class ParitySampleTestModule extends AgentModule {

    public ParitySampleTestModule(ModuleContext ctx) {
        super(ctx);
        ctx.require(ParityBaseTestModule.class);
        Spy spy = ctx.spy();

        ctx.tracer().exclude("com.example.paritytest.**");

        // a lambda where the script has a closure (no difference), and a declarative processor where the script has
        // a closure (a difference)
        SpyProcessor lambda = rec -> rec;
        spy.add(spy.instrument("PT_SAMPLE")
            .onEnter(spy.fetchArg("A", 0), lambda)
            .onSubmit(spy.format("MSG", "${A}"))
            .include(spy.byMethod("com.example.paritytest.Sample", "run")));
    }
}
