package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public class RuntimeExec {
    public Object run() throws java.io.IOException {
        return Runtime.getRuntime().exec("ls");
    }
}
