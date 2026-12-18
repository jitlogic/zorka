package com.jitlogic.zorka.core.test.ext.fixtures.okext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.Arrays;
import java.util.List;

/** Catalog of the {@code okext} fixture Extension. Uses only API and JDK classes (it is loaded from a jar). */
public class OkCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return Arrays.asList(
                ModuleCatalog.entry("okext/main", "com.jitlogic.zorka.core.test.ext.fixtures.okext.OkModule", OkModule::new, "com.example.okext."),
                ModuleCatalog.entry("okext/second", "com.jitlogic.zorka.core.test.ext.fixtures.okext.OkSecond", OkSecond::new));
    }
}
