package org.apache.http;

/** Test stub under httpclient 4.x's name: a benign target, or one whose getters throw. */
public class HttpHost {
    private final boolean hostile;

    public HttpHost(boolean hostile) {
        this.hostile = hostile;
    }

    private void check(String where) {
        if (hostile) {
            throw new com.jitlogic.zorka.instrument.test.support.InjectedFault("HttpHost." + where);
        }
    }

    public String getHostName() {
        check("getHostName");
        return "svc";
    }

    public int getPort() {
        check("getPort");
        return 8080;
    }

    public String getSchemeName() {
        check("getSchemeName");
        return "http";
    }

    public String toURI() {
        check("toURI");
        return "http://svc:8080";
    }
}
