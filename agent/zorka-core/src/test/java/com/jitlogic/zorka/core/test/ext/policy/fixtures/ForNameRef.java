package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public class ForNameRef {
    public Loader loader() {
        return Class::forName;
    }
}
