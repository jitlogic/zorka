package com.jitlogic.zorka.core.test.ext.fixtures.failext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.Collections;
import java.util.List;

/** Has no public no-arg constructor. */
public class ArgCatalog implements ModuleCatalog {

    public ArgCatalog(String arg) {
    }

    @Override
    public List<Entry> entries() {
        return Collections.emptyList();
    }
}
