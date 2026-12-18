package com.jitlogic.zorka.ext.testkit.fixture;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.List;

/** Fixture catalog of the test kit's own tests: one Module {@code kit/main}, triggered by {@code com.example.kit.}. */
public class KitCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return ModuleCatalog.of(
                ModuleCatalog.entry("kit/main", "com.jitlogic.zorka.ext.testkit.fixture.KitModule",
                        ctx -> new KitModule(ctx), "com.example.kit.")).entries();
    }
}
