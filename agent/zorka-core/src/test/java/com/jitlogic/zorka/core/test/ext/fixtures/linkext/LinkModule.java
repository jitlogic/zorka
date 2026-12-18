package com.jitlogic.zorka.core.test.ext.fixtures.linkext;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/** Its processor calls {@link LinkUse}, which links against an agent class the Extension cannot see. */
public class LinkModule extends AgentModule {

    public LinkModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SpyProcessor proc = rec -> {
            rec.put("LINKEXT", LinkUse.touch());
            return rec;
        };
        spy.add(spy.instrument("linkext.sdef")
                .include(spy.byMethod("com.example.linkext.Target", "run"))
                .onEnter(proc));
    }
}
