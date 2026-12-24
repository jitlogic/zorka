package com.example.annotatedapp;

import java.util.concurrent.Callable;

/** The test's own Span around the annotated calls; no annotations here. */
public final class Outer {

    private Outer() {
    }

    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }
}
