package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public class SetAccessibleUse {
    public void run(java.lang.reflect.Field f) {
        f.setAccessible(true);
    }
}
