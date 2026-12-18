package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;

/** Self-test Module of the parity harness; its script is {@code paritytest/base.bsh}. */
public class ParityBaseTestModule extends AgentModule {

    public ParityBaseTestModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        tracer.exclude("com.example.paritytest.**");

        // differs from the script in an argument of a core processor
        spy.add(spy.instrument("PT_BASE")
            .onEnter(spy.fetchArg("A", 0), spy.put("LEVEL", "2"))
            .include(spy.byMethod("com.example.paritytest.Base", "run")));

        // registered in the opposite order than in the script
        spy.add(spy.instrument("PT_ATTR_B")
            .onEnter(spy.fetchArg("A", 0), tracer.attr("pt.attr.b", "A"))
            .include(spy.byMethod("com.example.paritytest.Attr", "b")));

        spy.add(spy.instrument("PT_ATTR_A")
            .onEnter(spy.fetchArg("A", 0), tracer.attr("pt.attr.a", "A"))
            .include(spy.byMethod("com.example.paritytest.Attr", "a")));
    }
}
