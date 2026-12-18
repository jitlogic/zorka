package com.jitlogic.zorka.instrument.apache.fake;

import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;

/**
 * Stands in for {@code org.apache.catalina.connector.Request}: the servlet request methods, plus
 * {@code getRequest()} (the facade, which has {@code getRequestURI()}).
 */
public class FakeConnectorRequest extends FakeServletRequest {

    public FakeConnectorRequest(String uri, String method, String remoteUser) {
        super(uri, method, remoteUser);
    }

    public FakeServletRequest getRequest() {
        return this;
    }
}
