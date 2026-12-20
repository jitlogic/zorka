package com.example.http;

import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/** A javax and jakarta servlet request (stubs) with the getters the agent reads through Dyn. Not instrumented. */
public class TestRequest implements javax.servlet.ServletRequest, jakarta.servlet.ServletRequest {

    private final String method;
    private final String uri;
    private final Map<String, String> headers = new LinkedHashMap<String, String>();
    private final Map<String, String[]> params = new LinkedHashMap<String, String[]>();
    private String query;

    public TestRequest(String method, String uri) {
        this.method = method;
        this.uri = uri;
    }

    public TestRequest header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    /** Sets the query string (without {@code ?}); its parameters are not added to the parameter map. */
    public TestRequest query(String query) {
        this.query = query;
        return this;
    }

    public String getQueryString() {
        return query;
    }

    /** As containers do: the request URL with the query appended. */
    public StringBuffer getRequestURL() {
        StringBuffer sb = new StringBuffer(getScheme()).append("://").append(getServerName()).append(':')
            .append(getServerPort()).append(uri);
        return query != null ? sb.append('?').append(query) : sb;
    }

    public TestRequest param(String name, String value) {
        params.put(name, new String[]{value});
        return this;
    }

    public String getMethod() {
        return method;
    }

    public String getRequestURI() {
        return uri;
    }

    public String getScheme() {
        return "http";
    }

    public String getServerName() {
        return "localhost";
    }

    public int getServerPort() {
        return 8080;
    }

    public String getRemoteAddr() {
        return "127.0.0.1";
    }

    public String getProtocol() {
        return "HTTP/1.1";
    }

    public long getContentLengthLong() {
        return 12L;
    }

    public String getRemoteUser() {
        return null;
    }

    public Map<String, String[]> getParameterMap() {
        return params;
    }

    public String getHeader(String name) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    public Enumeration<String> getHeaderNames() {
        return Collections.enumeration(headers.keySet());
    }

    public Enumeration<String> getHeaders(String name) {
        String v = getHeader(name);
        return Collections.enumeration(v != null ? Collections.singletonList(v) : Collections.<String>emptyList());
    }

    public Map<String, String> headers() {
        return headers;
    }
}
