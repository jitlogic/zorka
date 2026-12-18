package com.jitlogic.zorka.instrument.test.policy;

import com.jitlogic.zorka.core.spy.SpyLib;

/**
 * Breaks the Policy Check twice: references a core class (a parameter type and a call on it) and calls
 * {@code System.exit}. Never loaded or run; the test reads its class file.
 */
public class CoreUsingClass {

    public static void run(SpyLib spy) {
        spy.toString();
        System.exit(1);
    }
}
