package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public class RuntimeHook {
    public void run(Thread hook) {
        Runtime.getRuntime().addShutdownHook(hook);
    }
}
