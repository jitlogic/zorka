package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.Timed;

public interface MeteredInterface {

    @Timed("app.by.default")
    default void byDefault() {
    }
}
