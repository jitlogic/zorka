package com.jitlogic.zorka.core.test.ext.fixtures.linkext;

/** References a core class: fails with NoClassDefFoundError when first run from an Extension loader. */
public class LinkUse {

    public static Object touch() {
        return com.jitlogic.zorka.core.spy.SpyClassLookup.INSTANCE;
    }
}
