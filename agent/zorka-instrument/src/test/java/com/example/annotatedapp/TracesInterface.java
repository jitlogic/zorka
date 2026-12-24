package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.Trace;

public interface TracesInterface {

    @Trace("default")
    default void byDefault() {
    }
}
