package com.jitlogic.zorka.instrument.apache.fake;

import com.jitlogic.zorka.instrument.http.fake.FakeCookie;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** Stands in for {@code org.apache.catalina.connector.Response}: status, cookies and the coyote response. */
public class FakeConnectorResponse {

    private final int status;
    private final List<FakeCookie> cookies = new ArrayList<FakeCookie>();
    private final FakeCoyoteResponse coyoteResponse = new FakeCoyoteResponse();

    public FakeConnectorResponse(int status) {
        this.status = status;
    }

    public FakeConnectorResponse header(String name, String... values) {
        coyoteResponse.getMimeHeaders().add(name, values);
        return this;
    }

    public FakeConnectorResponse cookie(String name, String value) {
        cookies.add(new FakeCookie(name, value));
        return this;
    }

    public int getStatus() {
        return status;
    }

    public FakeCookie[] getCookies() {
        return cookies.toArray(new FakeCookie[0]);
    }

    public Collection<String> getHeaderNames() {
        return Collections.list(coyoteResponse.getMimeHeaders().names());
    }

    public FakeCoyoteResponse getCoyoteResponse() {
        return coyoteResponse;
    }
}
