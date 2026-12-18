package com.jitlogic.zorka.core.test.ext.fixtures.badext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.Collections;
import java.util.List;

/** Catalog of the {@code badext} fixture: fine by itself, but the jar also holds {@link BadExit}. */
public class BadCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return Collections.emptyList();
    }
}
