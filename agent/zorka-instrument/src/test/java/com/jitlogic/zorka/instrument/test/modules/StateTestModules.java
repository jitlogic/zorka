package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;

import java.util.concurrent.atomic.AtomicInteger;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/**
 * Test Modules that declare state gauges ({@link TestModules#state()}; not in {@link TestModules#catalog()}).
 * {@code test/state} declares the gauge set {@link #FAMILY} through the Probe Group {@link #GROUP} and tracks
 * {@link StateFixture}s with the Probe {@code FX_STATE} ({@code trackState} of the record fields {@code THIS} and
 * {@code NAME} on return); {@code test/state-call} declares a gauge whose path calls a method.
 */
public final class StateTestModules {

    private static final String PKG = "com.jitlogic.zorka.instrument.test.modules.StateTestModules$";

    public static final String GROUP = "fixture.pool";
    public static final String FAMILY = "fixture.pool";
    public static final String INSTANCE = "fixture.pool.name";

    private StateTestModules() {
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            entry("test/state", PKG + "State", ctx -> new State(ctx)),
            entry("test/state-call", PKG + "StateCall", ctx -> new StateCall(ctx)));
    }

    /** A pool-like object whose getters count their calls; {@code getBroken()} throws. */
    public static class StateFixture {
        public final AtomicInteger reads = new AtomicInteger();
        public volatile int active = 3, idle = 5;
        public volatile boolean running = true;

        public int getActive() {
            reads.incrementAndGet();
            return active;
        }

        public int getIdle() {
            reads.incrementAndGet();
            return idle;
        }

        public boolean isRunning() {
            reads.incrementAndGet();
            return running;
        }

        public int getBroken() {
            reads.incrementAndGet();
            throw new IllegalStateException("broken pool");
        }
    }

    /**
     * Group {@link #GROUP}: gauge set {@link #FAMILY} (instance label {@link #INSTANCE}) with
     * {@code fixture.pool.connection.count} ({@code state=active}, {@code state=idle}), {@code fixture.pool.running},
     * {@code fixture.pool.broken} (a throwing getter) and {@code fixture.pool.missing} (no such getter).
     */
    public static class State extends AgentModule {
        public final ProbeGroup group;
        public final GaugeSet set;

        public State(ModuleContext ctx) {
            super(ctx);
            group = ctx.group(GROUP);
            set = group.metrics().gaugeSet(FAMILY, INSTANCE)
                .gauge("fixture.pool.connection.count", "{connection}", "state=active", "active")
                .gauge("fixture.pool.connection.count", "{connection}", "state=idle", "idle")
                .gauge("fixture.pool.running", "{instance}", null, "running")
                .gauge("fixture.pool.broken", "{connection}", null, "broken")
                .gauge("fixture.pool.missing", "{connection}", null, "noSuchGetter");
            Spy spy = ctx.spy();
            group.add(spy.instrument("FX_STATE")
                .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "run"))
                .onReturn(spy.trackState(set, "THIS", "NAME")));
        }
    }

    /** Gauge set {@code fixture.call} whose gauge {@code fixture.call.size} has a path that calls {@code size()}. */
    public static class StateCall extends AgentModule {
        public final GaugeSet set;

        public StateCall(ModuleContext ctx) {
            super(ctx);
            set = ctx.metrics().gaugeSet("fixture.call", "fixture.call.name")
                .gauge("fixture.call.size", "{item}", null, "items", "size()");
        }
    }
}
