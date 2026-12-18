package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.ModuleCatalog;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/** Catalog of the self-test pair of the parity harness. */
public final class ParityTestModules {

    /** The one Module Trigger of {@code paritytest/sample}. */
    public static final String SAMPLE_TRIGGER = "com.example.paritytest.";

    private ParityTestModules() {
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            entry("paritytest/base", ParityBaseTestModule.class.getName(),
                ctx -> new ParityBaseTestModule(ctx)),
            entry("paritytest/attrs", ParityAttrsTestModule.class.getName(),
                ctx -> new ParityAttrsTestModule(ctx)),
            entry("paritytest/sample", ParitySampleTestModule.class.getName(),
                ctx -> new ParitySampleTestModule(ctx), SAMPLE_TRIGGER));
    }
}
