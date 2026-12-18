package com.jitlogic.zorka.instrument.http.fake;

/** Stands in for a {@code javax.servlet.http.Cookie}. */
public class FakeCookie {

    private final String name;
    private final String value;

    public FakeCookie(String name, String value) {
        this.name = name;
        this.value = value;
    }

    public String getName() {
        return name;
    }

    public String getValue() {
        return value;
    }
}
