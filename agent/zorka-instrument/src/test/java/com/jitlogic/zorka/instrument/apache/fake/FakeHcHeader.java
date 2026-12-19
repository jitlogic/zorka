package com.jitlogic.zorka.instrument.apache.fake;

/** Stands in for a header of httpclient 3.x ({@code Header}) and 4.x ({@code org.apache.http.Header}). */
public class FakeHcHeader {

    private final String name;
    private final String value;

    public FakeHcHeader(String name, String value) {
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
