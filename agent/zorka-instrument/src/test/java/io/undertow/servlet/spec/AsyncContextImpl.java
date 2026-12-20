package io.undertow.servlet.spec;

/** Test stub under Undertow's name ({@code UNDERTOW_ASYNC_*} hook it): the async context of an exchange. */
public class AsyncContextImpl {

    private final Object exchange;

    public AsyncContextImpl(Object exchange) {
        this.exchange = exchange;
    }

    public void handleError(Throwable error) {
        // listeners, error dispatch
    }

    private void onAsyncTimeout() {
        // listeners
    }
}
