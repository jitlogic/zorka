package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public class ForNameCall {
    public Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name);
    }
}
