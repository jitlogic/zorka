package com.jitlogic.zorka.core.test.ext.policy.fixtures;

import java.util.concurrent.Executors;

public class ExecutorsUse {
    public Object run() {
        return Executors.newFixedThreadPool(1);
    }
}
