package com.jitlogic.zorka.core.test.ext.fixtures.linkext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.Collections;
import java.util.List;

/** Catalog of the {@code linkext} fixture (loads only with {@code ext.linkext.policy = warn}). */
public class LinkCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return Collections.singletonList(ModuleCatalog.entry("linkext/main", "com.jitlogic.zorka.core.test.ext.fixtures.linkext.LinkModule", LinkModule::new));
    }
}
