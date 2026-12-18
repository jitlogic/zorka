package com.jitlogic.zorka.core.test.ext.fixtures.badext;

/** Policy Check violations; never run. */
public class BadExit {

    public void exit() {
        System.exit(1);
    }

    public void halt() {
        Runtime.getRuntime().halt(1);
    }
}
