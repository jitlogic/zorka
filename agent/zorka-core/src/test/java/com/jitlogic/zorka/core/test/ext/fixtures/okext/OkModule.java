package com.jitlogic.zorka.core.test.ext.fixtures.okext;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.ZabbixKey;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Fixture Module: a lambda processor (throws when the record has {@code THROW}, else puts the call count in
 * {@code OKEXT}), Zabbix Keys, a stop hook and a scheduled task (throws when {@code okext.task.throw = yes}).
 * The constructor throws when {@code okext.ctor.throw = yes}.
 */
public class OkModule extends AgentModule {

    private final AtomicLong calls = new AtomicLong();
    private final AtomicLong ticks = new AtomicLong();

    public OkModule(ModuleContext ctx) {
        super(ctx);
        if (ctx.config().bool("okext.ctor.throw", false)) {
            throw new IllegalStateException("okext ctor boom");
        }
        Spy spy = ctx.spy();
        SpyProcessor proc = rec -> {
            if (rec.containsKey("THROW")) {
                throw new IllegalStateException("okext boom");
            }
            rec.put("OKEXT", calls.incrementAndGet());
            return rec;
        };
        spy.add(spy.instrument("okext.sdef")
                .include(spy.byMethod("com.example.okext.Target", "run"))
                .onEnter(proc));
        ctx.onStop(() -> ctx.log().info("okext stop " + ctx.moduleId() + " on " + Thread.currentThread().getName()));
        ctx.schedule(() -> {
            if (ctx.config().bool("okext.task.throw", false)) {
                throw new IllegalStateException("okext task boom");
            }
            ticks.incrementAndGet();
        }, 1000, 1000);
    }

    @ZabbixKey("okext.calls")
    public long calls() {
        return calls.get();
    }

    @ZabbixKey("okext.ticks")
    public long ticks() {
        return ticks.get();
    }

    @ZabbixKey("okext.fail")
    public String fail() {
        throw new IllegalStateException("okext key boom");
    }
}
