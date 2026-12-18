package com.jitlogic.zorka.core.test.ext.policy.fixtures;

public interface Loader {
    Class<?> load(String name) throws Exception;
}
