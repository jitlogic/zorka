package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.Tracer;

/** Self-test Module of the parity harness; its script is {@code paritytest/attrs.bsh}. */
public class ParityAttrsTestModule extends AgentModule {

    public ParityAttrsTestModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        Tracer tracer = ctx.tracer();

        spy.add(spy.instrument("PT_AGENT_ATTRS")
            .onEnter(spy.fetchArg("A", 0), tracer.formatAttrs(ctx.agentAttrs(), "pt.arg", "${A}"))
            .include(spy.byMethod("com.example.paritytest.Attrs", "run")));
    }
}
