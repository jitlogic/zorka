package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/**
 * Test Module {@code test/messaging} declaring the shared messaging metrics ({@link MessagingMetrics}) through two
 * Probe Groups and the Module-level metrics; not in {@link TestModules#catalog()}.
 */
public final class MessagingTestModules {

    private static final String PKG = "com.jitlogic.zorka.instrument.test.modules.MessagingTestModules$";

    public static final String GROUP_A = "fixture.messaging.a";
    public static final String GROUP_B = "fixture.messaging.b";

    private MessagingTestModules() {
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(entry("test/messaging", PKG + "Messaging", ctx -> new Messaging(ctx)));
    }

    /** Declares every {@link MessagingMetrics} metric on both groups and on the Module. */
    public static class Messaging extends AgentModule {
        public final Spy spy;
        public final ProbeGroup groupA, groupB;
        public final MessagingMetrics a, b, module;

        public Messaging(ModuleContext ctx) {
            super(ctx);
            spy = ctx.spy();
            groupA = ctx.group(GROUP_A);
            groupB = ctx.group(GROUP_B);
            a = MessagingMetrics.declare(groupA.metrics());
            b = MessagingMetrics.declare(groupB.metrics());
            module = MessagingMetrics.declare(ctx.metrics());
        }
    }
}
