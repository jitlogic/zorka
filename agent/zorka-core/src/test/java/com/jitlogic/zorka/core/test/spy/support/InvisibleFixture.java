package com.jitlogic.zorka.core.test.spy.support;

import com.jitlogic.zorka.core.test.spy.support.ann.Part;

/** Has only annotations with class retention, which the JVM drops. */
public class InvisibleFixture {

    @Part("one")
    public String one() {
        return "one";
    }

    @Part("two")
    public String two() {
        return "two";
    }

    public String plain() {
        return "plain";
    }
}
