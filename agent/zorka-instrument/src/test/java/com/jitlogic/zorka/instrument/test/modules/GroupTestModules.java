package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/** Test Modules that register their Probes through Probe Groups. */
public final class GroupTestModules {

    private static final String PKG = "com.jitlogic.zorka.instrument.test.modules.GroupTestModules$";

    private GroupTestModules() {
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            entry("test/groups", PKG + "Groups", ctx -> new Groups(ctx)),
            entry("test/shared-a", PKG + "SharedA", ctx -> new SharedA(ctx)),
            entry("test/shared-b", PKG + "SharedB", ctx -> new SharedB(ctx)),
            entry("test/group-conflict", PKG + "Conflict", ctx -> new Conflict(ctx)));
    }

    private static SpyDefinition def(Spy spy, String name) {
        return spy.instrument(name).include(spy.byMethod("com.example.fakeapp.FakeAppClass", "run"));
    }

    /** FX_PLAIN (guarded by fx.g) through a group, FX_OPT through an optional group, FX_NONE through no group. */
    public static class Groups extends AgentModule {
        public final ProbeGroup plain;
        public final ProbeGroup opt;

        public Groups(ModuleContext ctx) {
            super(ctx);
            Spy spy = ctx.spy();
            plain = ctx.group("fx.plain");
            opt = ctx.optionalGroup("fx.opt");
            plain.add(def(spy, "FX_PLAIN").guard("fx.g"));
            opt.add(def(spy, "FX_OPT"));
            spy.add(def(spy, "FX_NONE"));
        }
    }

    /** Joins group {@code fx.shared}. */
    public static class SharedA extends AgentModule {
        public final ProbeGroup shared;

        public SharedA(ModuleContext ctx) {
            super(ctx);
            shared = ctx.group("fx.shared");
            shared.add(def(ctx.spy(), "FX_SHARED_A"));
        }
    }

    /** Joins group {@code fx.shared}. */
    public static class SharedB extends AgentModule {
        public final ProbeGroup shared;

        public SharedB(ModuleContext ctx) {
            super(ctx);
            shared = ctx.group("fx.shared");
            shared.add(def(ctx.spy(), "FX_SHARED_B"));
        }
    }

    /** Declares {@code fx.plain} as optional, which {@link Groups} declared as not optional. */
    public static class Conflict extends AgentModule {
        public Conflict(ModuleContext ctx) {
            super(ctx);
            ctx.optionalGroup("fx.plain");
        }
    }
}
