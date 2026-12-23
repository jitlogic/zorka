package org.apache.http.impl.nio.client;

import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;

/** Test stub under HttpAsyncClient 4.x's name: {@code prepare} begins the request of a handler. */
public class MainClientExec {
    public void prepare(HttpHost target, HttpRequest original, InternalState state, AbstractClientExchangeHandler handler,
                        Runnable inside) {
        if (inside != null) {
            inside.run();
        }
    }

    /** The library's signature, which the matcher of the begin point requires (for transformed calls). */
    public void prepare(HttpHost target, HttpRequest original, InternalState state,
                        AbstractClientExchangeHandler handler) {
    }
}
