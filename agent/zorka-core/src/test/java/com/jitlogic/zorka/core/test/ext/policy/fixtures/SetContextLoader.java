package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public class SetContextLoader {
    public void run() {
        Thread.currentThread().setContextClassLoader(null);
    }
}
