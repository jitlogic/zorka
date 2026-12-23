package org.apache.http.impl.nio.client;

import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.apache.http.HttpHost;
import org.apache.http.concurrent.BasicFuture;

/** Test stub under HttpAsyncClient 4.x's name: {@code execute} runs the exec's {@code prepare}, as the library does. */
public class CloseableHttpAsyncClient {

    public Object execute(String method, String uri) {
        Wire.HcRequest request = new Wire.HcRequest(method, uri);
        BasicFuture future = new BasicFuture();
        new MainClientExec().prepare(new HttpHost(false), request, new InternalState(),
            new DefaultClientExchangeHandlerImpl(future));
        Wire.sent(request);
        return future;
    }
}
