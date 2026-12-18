package com.jitlogic.zorka.ext.sample;

/**
 * Stands in for {@code org.apache.catalina.connector.Request}: a public class with the two methods of
 * {@link SampleRequest}, not implementing it (as a class of the application's loader never does).
 */
public class FakeRequest {

    private final String method;
    private final String uri;
    private final boolean failing;

    public FakeRequest(String method, String uri) {
        this(method, uri, false);
    }

    private FakeRequest(String method, String uri, boolean failing) {
        this.method = method;
        this.uri = uri;
        this.failing = failing;
    }

    /** A request whose {@code getMethod()} throws an {@code Error} (which the glue does not swallow). */
    public static FakeRequest failing() {
        return new FakeRequest("GET", "/fail", true);
    }

    public String getMethod() {
        if (failing) {
            throw new AssertionError("getMethod failed");
        }
        return method;
    }

    public String getRequestURI() {
        return uri;
    }
}
