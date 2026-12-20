package com.example.webflux;

/** Like Spring's {@code PathPattern}: {@code getPatternString()}; its {@code toString()} is no pattern. */
public final class FakePathPattern {

    private final String pattern;

    public FakePathPattern(String pattern) {
        this.pattern = pattern;
    }

    public String getPatternString() {
        return pattern;
    }

    @Override
    public String toString() {
        return "FakePathPattern@" + Integer.toHexString(hashCode());
    }
}
