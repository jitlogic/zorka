package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public class RuntimeHalt {
    public void run() {
        Runtime.getRuntime().halt(1);
    }
}
