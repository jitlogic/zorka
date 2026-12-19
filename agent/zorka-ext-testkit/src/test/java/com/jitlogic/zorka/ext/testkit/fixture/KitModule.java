package com.jitlogic.zorka.ext.testkit.fixture;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.ZabbixKey;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Fixture Module: sdef {@code kit.sdef} on {@code com.example.kit.Target.run} whose enter chain counts calls (and
 * throws when the record has {@code THROW}), puts {@code KIT} and stores it as trace attribute {@code kit.attr}; its
 * return chain puts {@code RET}. Key {@code kit.calls}; the stop hook logs the call count.
 */
public class KitModule extends AgentModule {

    private final AtomicLong calls = new AtomicLong();

    public KitModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SpyProcessor counter = rec -> {
            if (rec.containsKey("THROW")) {
                throw new IllegalStateException("kit boom");
            }
            if (rec.containsKey("LOG")) {
                ctx.log().info("got {}", rec.get("LOG"));
            }
            rec.put("KIT", "kit-" + calls.incrementAndGet());
            return rec;
        };
        SpyProcessor ret = rec -> {
            rec.put("RET", Boolean.TRUE);
            return rec;
        };
        SpyProcessor stopper = rec -> rec.containsKey("STOP") ? null : rec;
        spy.add(spy.instrument("kit.sdef")
                .include(spy.byMethod("com.example.kit.Target", "run"))
                .onEnter(stopper, counter, ctx.tracer().attr("kit.attr", "KIT"))
                .onReturn(ret));
        ctx.onStop(() -> ctx.log().info("kit stopped after {} calls", calls.get()));
    }

    @ZabbixKey("kit.calls")
    public long calls() {
        return calls.get();
    }
}
