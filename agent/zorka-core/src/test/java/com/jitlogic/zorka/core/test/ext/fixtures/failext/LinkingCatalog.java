package com.jitlogic.zorka.core.test.ext.fixtures.failext;

import com.jitlogic.zorka.core.test.ext.fixtures.failext.missing.MissingBase;

/** Its superclass is missing from the jar: linking fails with {@code NoClassDefFoundError}. */
public class LinkingCatalog extends MissingBase {
}
