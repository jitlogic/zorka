package com.jitlogic.zorka.core.test.ext.fixtures.failext.missing;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.Collections;
import java.util.List;

/** Not in the {@code failext} jar (only the classes of the package itself are copied, not its sub-packages). */
public class MissingBase implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return Collections.emptyList();
    }
}
