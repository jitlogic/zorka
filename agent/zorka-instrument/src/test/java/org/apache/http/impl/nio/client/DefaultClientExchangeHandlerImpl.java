package org.apache.http.impl.nio.client;

/** Test stub under HttpAsyncClient 4.x's name: the private final field {@code resultFuture}. */
public class DefaultClientExchangeHandlerImpl extends AbstractClientExchangeHandler {
    private final Object resultFuture;

    public DefaultClientExchangeHandlerImpl(Object resultFuture) {
        this.resultFuture = resultFuture;
    }
}
