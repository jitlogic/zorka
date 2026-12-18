package com.jitlogic.zorka.instrument.apache.fake;

/** Stands in for {@code org.apache.coyote.Response}. */
public class FakeCoyoteResponse {

    private final FakeMimeHeaders mimeHeaders = new FakeMimeHeaders();

    public FakeMimeHeaders getMimeHeaders() {
        return mimeHeaders;
    }
}
