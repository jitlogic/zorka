package org.apache.hc.core5.http;

/** Test stub under httpcomponents 5.x's name. */
public class HttpHost {
    private final boolean hostile;

    public HttpHost(boolean hostile) {
        this.hostile = hostile;
    }

    public String getHostName() {
        return "svc";
    }

    public String getSchemeName() {
        return "http";
    }

    public String toURI() {
        if (hostile) {
            throw new com.jitlogic.zorka.instrument.test.support.InjectedFault("HttpHost.toURI");
        }
        return "http://svc:8080";
    }
}
