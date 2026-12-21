package org.apache.http.client.methods;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/** Test stub under httpclient 4.x's name: status 200, or getters that throw. */
public class CloseableHttpResponse {
    private final boolean hostile;

    public CloseableHttpResponse(boolean hostile) {
        this.hostile = hostile;
    }

    /** {@code StatusLine}. */
    public static class Status {
        public int getStatusCode() {
            return 200;
        }
    }

    public Status getStatusLine() {
        if (hostile) {
            throw new InjectedFault("CloseableHttpResponse.getStatusLine");
        }
        return new Status();
    }
}
