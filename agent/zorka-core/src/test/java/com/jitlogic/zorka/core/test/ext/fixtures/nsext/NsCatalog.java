package com.jitlogic.zorka.core.test.ext.fixtures.nsext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.Arrays;
import java.util.List;

/**
 * Catalog of the {@code nsext} fixture: {@code nsext/a} is in the namespace, {@code other/b} is not, and
 * {@code nsext/builtin} is the id of a built-in test Module.
 */
public class NsCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return Arrays.asList(
                ModuleCatalog.entry("nsext/a", "com.jitlogic.zorka.core.test.ext.fixtures.nsext.NsModule", NsModule::new),
                ModuleCatalog.entry("other/b", "com.jitlogic.zorka.core.test.ext.fixtures.nsext.NsModule", NsModule::new),
                ModuleCatalog.entry("nsext/builtin", "com.jitlogic.zorka.core.test.ext.fixtures.nsext.NsModule", NsModule::new));
    }
}
