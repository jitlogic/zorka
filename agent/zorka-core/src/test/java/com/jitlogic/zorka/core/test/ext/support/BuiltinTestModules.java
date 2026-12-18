package com.jitlogic.zorka.core.test.ext.support;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;

/** Built-in Modules of the Extension tests (on the test class path, so not namespaced). */
public final class BuiltinTestModules {

    private BuiltinTestModules() {
    }

    /** Has the id {@code nsext/builtin} and a key {@code nsext.shadow} that the {@code nsext} fixture also has. */
    public static class ShadowModule extends AgentModule {

        public ShadowModule(ModuleContext ctx) {
            super(ctx);
        }

        @ZabbixKey("nsext.shadow")
        public String shadow() {
            return "builtin";
        }
    }

    /** Instruments {@code TestClass1.trivialMethod} with a processor that always throws. */
    public static class FailingModule extends AgentModule {

        public FailingModule(ModuleContext ctx) {
            super(ctx);
            Spy spy = ctx.spy();
            SpyProcessor proc = rec -> {
                throw new IllegalStateException("builtin boom");
            };
            spy.add(spy.instrument("builtin.fail")
                    .include(spy.byMethod(BytecodeInstrumentationFixture.TCLASS1, "trivialMethod"))
                    .onEnter(proc));
        }
    }

    public static final ModuleCatalog CATALOG = ModuleCatalog.of(
            ModuleCatalog.entry("builtin/fail", FailingModule.class.getName(), FailingModule::new),
            ModuleCatalog.entry("nsext/builtin", ShadowModule.class.getName(), ShadowModule::new));
}
