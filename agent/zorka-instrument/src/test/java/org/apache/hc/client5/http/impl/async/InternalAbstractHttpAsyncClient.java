package org.apache.hc.client5.http.impl.async;

/** Test stub under httpcomponents 5.x's name: the (package-private in the library) {@code executeImmediate}. */
public class InternalAbstractHttpAsyncClient {

    /** Runs {@code inside} (the completion before the method returns), the scope is the third argument. */
    public void executeImmediate(Object request, Object producer, Object scope, Object chain, Runnable inside) {
        if (inside != null) {
            inside.run();
        }
    }
}
