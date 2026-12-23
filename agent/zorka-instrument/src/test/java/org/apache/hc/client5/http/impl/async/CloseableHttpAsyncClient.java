package org.apache.hc.client5.http.impl.async;

import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;

/** Test stub under httpcomponents 5.x's name: {@code execute} runs {@code executeImmediate}, as the library does. */
public class CloseableHttpAsyncClient {

    public Object execute(String method, String uri) {
        ApacheFakes.Hc5Request request = new ApacheFakes.Hc5Request(method, "http", "svc:8080", uri);
        ApacheFakes.Future future = new ApacheFakes.Future();
        new InternalAbstractHttpAsyncClient().executeImmediate(request, null,
            new ApacheFakes.Hc5Scope(request, future, new ApacheFakes.Hc5Host("http", "svc", 8080)), null, null);
        Wire.sent(request);
        return future;
    }
}
