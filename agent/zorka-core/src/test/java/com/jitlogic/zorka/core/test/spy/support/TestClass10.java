package com.jitlogic.zorka.core.test.spy.support;

/** Constructor chaining with an argument that is a {@code new} expression: {@code this(new …)}. */
public class TestClass10 {

    private final StringBuilder name;

    public TestClass10() {
        this(new StringBuilder("chained"));
    }

    public TestClass10(StringBuilder name) {
        this.name = name;
    }

    public String name() {
        return name.toString();
    }
}
