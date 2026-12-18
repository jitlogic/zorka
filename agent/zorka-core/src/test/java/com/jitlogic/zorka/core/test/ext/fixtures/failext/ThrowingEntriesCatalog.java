package com.jitlogic.zorka.core.test.ext.fixtures.failext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.List;

/** Its entry list throws. */
public class ThrowingEntriesCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        throw new IllegalStateException("entries boom");
    }
}
