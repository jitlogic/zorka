package org.apache.hc.client5.http.impl.classic;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/** Test stub under httpcomponents 5.x's name: code 200, or getters that throw. */
public class CloseableHttpResponse {
    private final boolean hostile;

    public CloseableHttpResponse(boolean hostile) {
        this.hostile = hostile;
    }

    public int getCode() {
        if (hostile) {
            throw new InjectedFault("CloseableHttpResponse.getCode");
        }
        return 200;
    }

    public String getVersion() {
        if (hostile) {
            throw new InjectedFault("CloseableHttpResponse.getVersion");
        }
        return "HTTP/1.1";
    }
}
