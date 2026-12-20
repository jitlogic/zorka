package com.jitlogic.zorka.instrument.http.fake;

import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stands in for an {@code HttpServletRequest}: headers as {@code Enumeration}s, cookies as an array. */
public class FakeServletRequest {

    private final String uri;
    private final String method;
    private final String remoteUser;
    private final Map<String, String[]> params = new LinkedHashMap<String, String[]>();
    private final Map<String, List<String>> headers = new LinkedHashMap<String, List<String>>();
    private FakeCookie[] cookies = new FakeCookie[0];

    public FakeServletRequest(String uri, String method, String remoteUser) {
        this.uri = uri;
        this.method = method;
        this.remoteUser = remoteUser;
    }

    public FakeServletRequest param(String name, String... values) {
        params.put(name, values);
        return this;
    }

    public FakeServletRequest header(String name, String... values) {
        headers.put(name, java.util.Arrays.asList(values));
        return this;
    }

    public FakeServletRequest cookies(FakeCookie... cookies) {
        this.cookies = cookies;
        return this;
    }

    public String getRequestURI() {
        return uri;
    }

    public String getMethod() {
        return method;
    }

    public String getRemoteUser() {
        return remoteUser;
    }

    public Map<String, String[]> getParameterMap() {
        return params;
    }

    public FakeCookie[] getCookies() {
        return cookies;
    }

    public Enumeration<String> getHeaderNames() {
        return Collections.enumeration(headers.keySet());
    }

    public String getHeader(String name) {
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }

    public String getScheme() {
        return "http";
    }

    public String getServerName() {
        return "shop.example";
    }

    public int getServerPort() {
        return 8080;
    }

    public String getRemoteAddr() {
        return "10.1.2.3";
    }

    public String getProtocol() {
        return "HTTP/1.1";
    }

    public long getContentLengthLong() {
        return -1L;
    }

    public Enumeration<String> getHeaders(String name) {
        List<String> values = headers.get(name);
        return values != null ? Collections.enumeration(values) : null;
    }
}
