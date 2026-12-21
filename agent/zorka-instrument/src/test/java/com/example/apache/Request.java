package com.example.apache;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/**
 * A request for either library generation: benign, or with getters that throw. Read through {@code Dyn} by name, so
 * it carries the getters of both ({@code getRequestLine} of 4.x; {@code getMethod}, {@code getAuthority},
 * {@code getPath} of 5.x).
 */
public class Request implements org.apache.http.HttpRequest, org.apache.hc.core5.http.ClassicHttpRequest {
    private final boolean hostile;
    public final java.util.List<String> headers = new java.util.ArrayList<String>();

    public Request(boolean hostile) {
        this.hostile = hostile;
    }

    private void check(String where) {
        if (hostile) {
            throw new InjectedFault("Request." + where);
        }
    }

    /** 4.x {@code RequestLine}. */
    public static class Line {
        public String getMethod() {
            return "GET";
        }

        public String getUri() {
            return "/a?q=1";
        }
    }

    @Override
    public Object getRequestLine() {
        check("getRequestLine");
        return new Line();
    }

    public String getMethod() {
        check("getMethod");
        return "GET";
    }

    public String getScheme() {
        check("getScheme");
        return "http";
    }

    public String getAuthority() {
        check("getAuthority");
        return "svc:8080";
    }

    public String getPath() {
        check("getPath");
        return "/a?q=1";
    }

    @Override
    public Object getFirstHeader(String name) {
        check("getFirstHeader");
        return null;
    }

    @Override
    public void addHeader(String name, String value) {
        check("addHeader");
        headers.add(name + "=" + value);
    }

    @Override
    public void addHeader(String name, Object value) {
        addHeader(name, String.valueOf(value));
    }
}
