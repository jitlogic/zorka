package com.jitlogic.zorka.core.test.ext.fixtures.failext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.List;

/** Its constructor throws. */
public class ThrowingCatalog implements ModuleCatalog {

    public ThrowingCatalog() {
        throw new IllegalStateException("catalog ctor boom");
    }

    @Override
    public List<Entry> entries() {
        return null;
    }
}
